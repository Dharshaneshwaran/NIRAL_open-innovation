//! Client for the worker's private `POST /internal/embed` (04 section 4).

use std::collections::HashMap;

use serde::{Deserialize, Serialize};

pub const TEXT_MODEL: &str = "ibm-granite/granite-embedding-small-english-r2";
pub const IMAGE_MODEL: &str = "google/siglip2-base-patch16-224";

#[derive(Clone)]
pub struct WorkerClient {
    http: reqwest::Client,
    base: String,
    key: String,
}

#[derive(Serialize)]
struct EmbedRequest<'a> {
    texts: [&'a str; 1],
    kinds: &'a [&'a str],
}

#[derive(Deserialize)]
struct EmbedResponse {
    #[serde(default)]
    text: Vec<Vec<f32>>,
    #[serde(default)]
    image_text: Vec<Vec<f32>>,
    models: HashMap<String, String>,
}

pub struct QueryVectors {
    pub text: Option<Vec<f32>>,
    pub image_text: Option<Vec<f32>>,
}

impl WorkerClient {
    pub fn new(base: String, key: String) -> Self {
        let http = reqwest::Client::builder()
            .timeout(std::time::Duration::from_secs(10))
            .build()
            .expect("reqwest client");
        Self {
            http,
            base: base.trim_end_matches('/').to_string(),
            key,
        }
    }

    /// Embeds one query. Fails loudly if the worker uses other models than the collections (04 section 4).
    pub async fn embed_query(
        &self,
        q: &str,
        text: bool,
        image: bool,
    ) -> Result<QueryVectors, String> {
        let mut kinds = Vec::new();
        if text {
            kinds.push("text");
        }
        if image {
            kinds.push("image_text");
        }
        let res = self
            .http
            .post(format!("{}/internal/embed", self.base))
            .header("X-Internal-Key", &self.key)
            .json(&EmbedRequest {
                texts: [q],
                kinds: &kinds,
            })
            .send()
            .await
            .map_err(|e| format!("worker unreachable: {e}"))?;
        if !res.status().is_success() {
            return Err(format!("worker returned {}", res.status()));
        }
        let body: EmbedResponse = res
            .json()
            .await
            .map_err(|e| format!("worker response: {e}"))?;
        for (kind, want) in [("text", TEXT_MODEL), ("image_text", IMAGE_MODEL)] {
            if let Some(got) = body.models.get(kind)
                && got != want
            {
                return Err(format!("worker model mismatch for {kind}: {got} != {want}"));
            }
        }
        Ok(QueryVectors {
            text: text.then(|| body.text.into_iter().next()).flatten(),
            image_text: image.then(|| body.image_text.into_iter().next()).flatten(),
        })
    }

    pub async fn healthy(&self) -> bool {
        matches!(self.http.get(format!("{}/healthz", self.base)).send().await, Ok(r) if r.status().is_success())
    }
}
