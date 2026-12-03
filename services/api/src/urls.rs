//! URL normalisation, identical to the worker's `links.normalize_url` (docs/05-ingestion.md
//! section 2, steps 3-5). Both must produce the same string so `url_hash` de-duplicates.

use sha2::{Digest, Sha256};
use url::Url;

const TRACKING: &[&str] = &[
    "igsh", "igshid", "si", "fbclid", "gclid", "ref", "ref_src", "s", "t", "share_id", "mibextid",
];

pub fn normalize(raw: &str) -> Result<String, &'static str> {
    let url = Url::parse(raw.trim()).map_err(|_| "not a valid URL")?;
    let scheme = url.scheme();
    if scheme != "http" && scheme != "https" {
        return Err("only http and https URLs are supported");
    }
    let host = url.host_str().ok_or("URL has no host")?.to_lowercase();
    let host = host.strip_prefix("www.").unwrap_or(&host).to_string();
    let netloc = match url.port() {
        Some(p) => format!("{host}:{p}"), // url crate already drops default ports
        None => host,
    };
    let query: Vec<String> = url
        .query_pairs()
        .filter(|(k, _)| {
            let k = k.to_lowercase();
            !k.starts_with("utm_") && !TRACKING.contains(&k.as_str())
        })
        .map(|(k, v)| {
            let enc =
                |s: &str| url::form_urlencoded::byte_serialize(s.as_bytes()).collect::<String>();
            format!("{}={}", enc(&k), enc(&v))
        })
        .collect();
    let mut path = url.path().to_string();
    if path.is_empty() {
        path = "/".into();
    }
    if path != "/" && path.ends_with('/') {
        path = path.trim_end_matches('/').to_string();
        if path.is_empty() {
            path = "/".into();
        }
    }
    let mut out = format!("{scheme}://{netloc}{path}");
    if !query.is_empty() {
        out.push('?');
        out.push_str(&query.join("&"));
    }
    Ok(out)
}

pub fn hash(normalized: &str) -> String {
    hex::encode(Sha256::digest(normalized.as_bytes()))
}

#[cfg(test)]
mod tests {
    use super::*;

    // Same cases as services/worker/tests/test_ingest.py::test_normalize_url.
    #[test]
    fn matches_worker_normalisation() {
        let cases = [
            (
                "https://WWW.Example.com/a/b/?utm_source=x&id=3#frag",
                "https://example.com/a/b?id=3",
            ),
            (
                "https://www.instagram.com/reel/ABC123/?igsh=xyz",
                "https://instagram.com/reel/ABC123",
            ),
            ("http://example.com:80/", "http://example.com/"),
            ("https://example.com:8443/x", "https://example.com:8443/x"),
            (
                "  https://x.com/u/status/1?s=20&t=abc  ",
                "https://x.com/u/status/1",
            ),
        ];
        for (raw, want) in cases {
            assert_eq!(normalize(raw).unwrap(), want, "{raw}");
        }
    }

    #[test]
    fn rejects_non_http() {
        assert!(normalize("ftp://example.com/x").is_err());
        assert!(normalize("not a url").is_err());
    }

    #[test]
    fn hash_is_sha256_hex() {
        assert_eq!(hash("https://example.com/").len(), 64);
    }
}
