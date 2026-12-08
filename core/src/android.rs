use crate::reader::{
    AccountSession, CatalogFilter, Chapter, DEFAULT_API, DEFAULT_IMAGES, DiscussionSession,
    FolderMutation, ReaderClient, ReaderError, RouteKind,
};
use jni::JNIEnv;
use jni::objects::{JObject, JString};
use jni::sys::jstring;
use serde::Deserialize;
use serde_json::{Value, json};
use std::path::Path;
use std::sync::{Arc, Mutex};

struct ActiveClient {
    api: String,
    images: String,
    proxy: Option<String>,
    session: Option<AccountSession>,
    client: Arc<ReaderClient>,
}

static CLIENT: Mutex<Option<ActiveClient>> = Mutex::new(None);

#[derive(Deserialize)]
struct Request {
    api: Option<String>,
    images: Option<String>,
    proxy: Option<String>,
    session: Option<AccountSession>,
    #[serde(flatten)]
    operation: Operation,
}

#[derive(Deserialize)]
#[serde(tag = "method", rename_all = "snake_case")]
enum Operation {
    ProbeRoute { kind: RouteKind },
    RefreshRoutes,
    WeeklyOptions,
    CatalogDirectory,
    Comments {
        album: u64,
        page: u32,
    },
    DiscussionLogin {
        website: String,
        username: String,
        password: String,
    },
    PublishComment {
        website: String,
        web_session: DiscussionSession,
        album: u64,
        text: String,
        reply: Option<u64>,
        author: String,
    },
    DailyCheckInStatus { day: u8 },
    CheckIn { day: u8 },
    Login {
        username: String,
        password: String,
    },
    ToggleFavorite {
        id: u64,
    },
    ManageFolder {
        mutation: FolderMutation,
    },
    Catalog {
        filter: CatalogFilter,
        page: u32,
        order: String,
    },
    Album {
        id: u64,
    },
    Cover {
        id: u64,
        cache: String,
    },
    Avatar {
        name: String,
        cache: String,
    },
    Chapter {
        album: u64,
        chapter: u64,
    },
    Page {
        chapter: Chapter,
        index: usize,
        cache: String,
    },
}

fn dispatch(input: &str) -> Result<Value, String> {
    if input.len() > 1024 * 1024 {
        return Err("request too large".into());
    }
    let request: Request = serde_json::from_str(input).map_err(|_| "invalid request")?;
    let api = request.api.as_deref().unwrap_or(DEFAULT_API);
    let images = request.images.as_deref().unwrap_or(DEFAULT_IMAGES);
    // Route checks can target a different origin and must never use the account cookie jar.
    match request.operation {
        Operation::ProbeRoute { kind } => {
            let client = ReaderClient::new(api, images, request.proxy.as_deref())
                .map_err(|error| error.to_string())?;
            return serde_json::to_value(client.probe_route(kind).map_err(|error| error.to_string())?)
                .map_err(|_| "invalid reader response".into());
        }
        Operation::RefreshRoutes => {
            let client = ReaderClient::new(api, images, request.proxy.as_deref())
                .map_err(|error| error.to_string())?;
            return serde_json::to_value(client.refresh_routes())
                .map_err(|_| "invalid reader response".into());
        }
        _ => {}
    }
    if let Operation::Login { username, password } = &request.operation {
        let client = ReaderClient::new(api, images, request.proxy.as_deref())
            .map_err(|error| error.to_string())?;
        return serde_json::to_value(
            client
                .login(username, password)
                .map_err(|error| error.to_string())?,
        )
        .map_err(|_| "invalid reader response".into());
    }
    let client = {
        let mut active = CLIENT.lock().map_err(|_| "reader unavailable")?;
        if let Some(existing) = active.as_ref().filter(|value| {
            value.api == api
                && value.images == images
                && value.proxy == request.proxy
                && value.session == request.session
        }) {
            Arc::clone(&existing.client)
        } else {
            let client = Arc::new(
                ReaderClient::with_session(
                    api,
                    images,
                    request.proxy.as_deref(),
                    request.session.as_ref(),
                )
                .map_err(|error| error.to_string())?,
            );
            *active = Some(ActiveClient {
                api: api.into(),
                images: images.into(),
                proxy: request.proxy,
                session: request.session,
                client: Arc::clone(&client),
            });
            client
        }
    };
    let response = match request.operation {
        Operation::ManageFolder { mutation } => {
            client
                .manage_folder(mutation)
                .map_err(|error| error.to_string())?;
            Ok(json!({"success": true}))
        }
        Operation::DiscussionLogin {
            website,
            username,
            password,
        } => serde_json::to_value(
            client
                .discussion_login(&website, &username, &password)
                .map_err(|error| error.to_string())?,
        ),
        Operation::PublishComment {
            website,
            web_session,
            album,
            text,
            reply,
            author,
        } => {
            client
                .publish_comment(&website, &web_session, album, &text, reply, &author)
                .map_err(|error| error.to_string())?;
            Ok(json!({"success": true}))
        }
        Operation::WeeklyOptions => {
            Ok(client.weekly_options().map_err(|error| error.to_string())?)
        }
        Operation::CatalogDirectory => Ok(client
            .catalog_directory()
            .map_err(|error| error.to_string())?),
        Operation::Comments { album, page } => Ok(client
            .comments(album, page)
            .map_err(|error| error.to_string())?),
        Operation::DailyCheckInStatus { day } => {
            Ok(json!({"signed":client.daily_check_in_status(day).map_err(|error| error.to_string())?}))
        }
        Operation::CheckIn { day } => {
            Ok(json!({"message":client.check_in(day).map_err(|error| error.to_string())?}))
        }
        Operation::Login { .. } => return Err("invalid request".into()),
        Operation::ToggleFavorite { id } => {
            Ok(json!({"favorite": client.toggle_favorite(id).map_err(|error| error.to_string())?}))
        }
        Operation::ProbeRoute { .. } | Operation::RefreshRoutes => return Err("invalid request".into()),
        Operation::Catalog {
            filter,
            page,
            order,
        } => {
            let favorites = matches!(&filter, CatalogFilter::Favorites { .. });
            serde_json::to_value(client.catalog(filter, page, &order).map_err(|error| {
                if favorites
                    && matches!(
                        error,
                        ReaderError::Authentication | ReaderError::Http(401) | ReaderError::Service(401)
                    )
                {
                    "favorite_login_required".to_owned()
                } else {
                    error.to_string()
                }
            })?)
        }
        Operation::Album { id } => {
            serde_json::to_value(client.album(id).map_err(|error| error.to_string())?)
        }
        Operation::Cover { id, cache } => Ok(
            json!({"path": client.cover(id, Path::new(&cache)).map_err(|error| error.to_string())?}),
        ),
        Operation::Avatar { name, cache } => Ok(
            json!({"path": client.avatar(&name, Path::new(&cache)).map_err(|error| error.to_string())?}),
        ),
        Operation::Chapter { album, chapter } => serde_json::to_value(
            client
                .chapter(album, chapter)
                .map_err(|error| error.to_string())?,
        ),
        Operation::Page {
            chapter,
            index,
            cache,
        } => serde_json::to_value(
            client
                .page_file(&chapter, index, Path::new(&cache))
                .map_err(|error| error.to_string())?,
        ),
    };
    response.map_err(|_| "invalid reader response".into())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_jasmine_nativeclient_NativeCore_request(
    mut env: JNIEnv,
    _receiver: JObject,
    request: JString,
) -> jstring {
    let Ok(input) = env
        .get_string(&request)
        .map(|value| value.to_string_lossy().into_owned())
    else {
        return std::ptr::null_mut();
    };
    let response = match std::panic::catch_unwind(|| dispatch(&input)) {
        Ok(Ok(value)) => json!({"data": value}),
        Ok(Err(error)) => json!({"error": error}),
        Err(_) => json!({"error": "reader unavailable"}),
    };
    env.new_string(response.to_string())
        .map(JString::into_raw)
        .unwrap_or(std::ptr::null_mut())
}
