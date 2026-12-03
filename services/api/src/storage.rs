//! Signed download links for frames and thumbnails in object storage (Cloudflare R2, S3 API).
//! Links expire after 15 minutes (D14 default); keys are never sent without a signature.

use std::time::Duration;

use rusty_s3::{Bucket, Credentials, S3Action, UrlStyle};

const LINK_TTL: Duration = Duration::from_secs(15 * 60);

#[derive(Clone)]
pub struct Storage {
    bucket: Bucket,
    credentials: Credentials,
}

impl Storage {
    /// Reads STORAGE_ENDPOINT, STORAGE_BUCKET, STORAGE_ACCESS_KEY_ID, STORAGE_SECRET_ACCESS_KEY.
    /// Returns None when they are not all set (files are then simply not linked).
    pub fn from_env() -> Option<Self> {
        let get = |k: &str| std::env::var(k).ok().filter(|v| !v.is_empty());
        let endpoint =
            url::Url::parse(&get("STORAGE_ENDPOINT")?).expect("STORAGE_ENDPOINT must be a URL");
        // R2 expects path-style URLs and the region "auto" (Cloudflare R2 S3 API docs).
        let bucket = Bucket::new(endpoint, UrlStyle::Path, get("STORAGE_BUCKET")?, "auto")
            .expect("valid bucket config");
        let credentials = Credentials::new(
            get("STORAGE_ACCESS_KEY_ID")?,
            get("STORAGE_SECRET_ACCESS_KEY")?,
        );
        Some(Self {
            bucket,
            credentials,
        })
    }

    /// Presigned GET URL for a key written by the worker (only keys under `hypermind/`).
    pub fn signed_get(&self, key: &str) -> Option<String> {
        if !key.starts_with("hypermind/") {
            return None;
        }
        Some(
            self.bucket
                .get_object(Some(&self.credentials), key)
                .sign(LINK_TTL)
                .to_string(),
        )
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn signs_only_hypermind_keys() {
        let s = Storage {
            bucket: Bucket::new(
                url::Url::parse("https://acct.r2.example").unwrap(),
                UrlStyle::Path,
                "b",
                "auto",
            )
            .unwrap(),
            credentials: Credentials::new("k", "s"),
        };
        let u = s.signed_get("hypermind/t/i/x.jpg").unwrap();
        assert!(
            u.starts_with("https://acct.r2.example/b/hypermind/t/i/x.jpg?")
                && u.contains("X-Amz-Signature=")
        );
        assert!(u.contains("X-Amz-Expires=900"));
        assert!(s.signed_get("other/x.jpg").is_none());
    }
}
