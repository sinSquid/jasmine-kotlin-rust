use super::{
    API_RESPONSE_LIMIT, ReaderClient, ReaderError, api_data, decode_encrypted_json, origin,
    read_body,
};
use reqwest::Url;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::time::{Duration, Instant};

pub const DEFAULT_API: &str = "https://www.cdngwc.net";
pub const DEFAULT_IMAGES: &str = "https://cdn-msp.jmdanjonproxy.vip";
const API_DIRECTORY_MIRRORS: [&str; 3] = [
    "https://rup4a04-c02.tos-cn-hongkong.bytepluses.com/newsvr-2025.txt",
    "https://rup4a04-c01.tos-ap-southeast-1.bytepluses.com/newsvr-2025.txt",
    "https://rup4a04-c03.tos-cn-beijing.bytepluses.com.cn/newsvr-2025.txt",
];
const DIRECTORY_KEY: &str = "diosfjckwpqpdfjkvnqQjsik";
const ROUTE_TIMEOUT: Duration = Duration::from_secs(4);

#[derive(Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum RouteKind {
    Api,
    Images,
}

#[derive(Serialize)]
pub struct RouteDirectory {
    api: Option<Vec<String>>,
    images: Option<Vec<String>>,
}

#[derive(Serialize)]
pub struct ConnectionStatus {
    milliseconds: u64,
    status: u16,
}

impl ReaderClient {
    pub fn refresh_routes(&self) -> RouteDirectory {
        let api = API_DIRECTORY_MIRRORS.iter().find_map(|mirror| {
            let response = self.http.get(*mirror).timeout(ROUTE_TIMEOUT).send().ok()?;
            let bytes = read_body(response, 64 * 1024).ok()?;
            parse_api_directory(&bytes).ok()
        });

        let mut sources = vec![self.api_origin.clone()];
        for candidate in
            std::iter::once(DEFAULT_API).chain(api.iter().flatten().map(String::as_str))
        {
            if let Ok(url) = origin(candidate)
                && !sources.contains(&url)
            {
                sources.push(url);
            }
        }
        let images = sources
            .iter()
            .take(4)
            .find_map(|source| self.discover_images(source));
        RouteDirectory { api, images }
    }

    pub fn probe_route(&self, kind: RouteKind) -> Result<ConnectionStatus, ReaderError> {
        let start = Instant::now();
        let status = match kind {
            RouteKind::Api => {
                self.route_settings(&self.api_origin, None)?;
                200
            }
            RouteKind::Images => {
                let logo = self
                    .image_origin
                    .join("media/logo/new_logo.png")
                    .map_err(|_| ReaderError::Configuration)?;
                self.http
                    .head(logo)
                    .timeout(ROUTE_TIMEOUT)
                    .send()?
                    .status()
                    .as_u16()
            }
        };
        Ok(ConnectionStatus {
            milliseconds: start.elapsed().as_millis() as u64,
            status,
        })
    }

    fn discover_images(&self, source: &Url) -> Option<Vec<String>> {
        let settings = self.route_settings(source, Some(1)).ok()?;
        let mut hosts = Vec::new();
        add_image_host(&mut hosts, &settings);
        let keys = settings.get("app_shunts").and_then(Value::as_array);
        let mut seen = vec![1];
        for key in keys
            .into_iter()
            .flatten()
            .filter_map(|entry| entry.get("key")?.as_u64())
        {
            if key == 0 || seen.contains(&key) {
                continue;
            }
            seen.push(key);
            if let Ok(settings) = self.route_settings(source, Some(key)) {
                add_image_host(&mut hosts, &settings);
            }
            if seen.len() == 8 {
                break;
            }
        }
        (!hosts.is_empty()).then_some(hosts)
    }

    fn route_settings(&self, source: &Url, shunt: Option<u64>) -> Result<Value, ReaderError> {
        let url = source
            .join("setting")
            .map_err(|_| ReaderError::Configuration)?;
        let (mut request, time) = self.signed_request(url, false, None)?;
        if let Some(key) = shunt {
            request = request.query(&[
                ("app_img_shunt", key.to_string().as_str()),
                ("lang", "TW"),
                ("t", time.as_str()),
            ]);
        }
        let response = request.timeout(ROUTE_TIMEOUT).send()?;
        api_data(&read_body(response, API_RESPONSE_LIMIT)?, &time)
    }
}

fn parse_api_directory(bytes: &[u8]) -> Result<Vec<String>, ReaderError> {
    let encoded = std::str::from_utf8(bytes).map_err(|_| ReaderError::Response)?;
    // Published by the API mirrors as a Base64 string, sometimes with a UTF-8 BOM.
    let payload =
        decode_encrypted_json(encoded.trim_start_matches('\u{feff}').trim(), DIRECTORY_KEY)?;
    let entries = payload
        .get("Server")
        .and_then(Value::as_array)
        .ok_or(ReaderError::Response)?;
    let mut hosts = Vec::new();
    for value in entries
        .iter()
        .filter_map(Value::as_str)
        .filter_map(discovered_origin)
    {
        if !hosts.contains(&value) {
            hosts.push(value);
        }
        if hosts.len() == 32 {
            break;
        }
    }
    if hosts.is_empty() {
        Err(ReaderError::Response)
    } else {
        Ok(hosts)
    }
}

fn add_image_host(hosts: &mut Vec<String>, settings: &Value) {
    if let Some(host) = settings
        .get("img_host")
        .and_then(Value::as_str)
        .and_then(discovered_origin)
        && !hosts.contains(&host)
    {
        hosts.push(host);
    }
}

fn discovered_origin(input: &str) -> Option<String> {
    let input = input.trim();
    let url = if input.contains("://") {
        origin(input).ok()?
    } else {
        origin(&format!("https://{input}")).ok()?
    };
    (url.scheme() == "https" && url.port() != Some(0)).then(|| url.origin().ascii_serialization())
}
