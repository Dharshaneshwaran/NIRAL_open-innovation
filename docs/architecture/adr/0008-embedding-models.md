# ADR 0008 — Embedding models

- **Status:** Accepted (2026-12-03). Replaces the model choices in 02-tech-stack.md and
  03-data-model.md (`BAAI/bge-small-en-v1.5`, CLIP ViT-B/32).
- **Research date:** 2026-12-03.

## Context

HyperMind needs three kinds of vectors:

1. **Text** for chunks and for one vector per item (map, similar items). Content is
   English-first: docs pages with code blocks, long transcripts, skill files, posts.
2. **Image + text in one space**, so a text query like "dark pricing cards" finds a
   screenshot or video frame.
3. **Keyword** matching for exact names (library names, commands, error strings).

Constraints from the architecture:
- Only the Python worker computes embeddings, for both documents and queries
  (ADR 0003). The worker host may be a laptop or a small cloud VM **without a GPU**
  [OPEN D2].
- Search latency target is under 800 ms including the query embedding (01 section 6).
- Licences must allow use in a product.
- The model must run locally and for free; no paid embedding API is required.

## What "best" means here

The highest-scoring open models on public leaderboards in late 2026 are large
(for example Qwen3-Embedding-8B, 8B parameters) and need a GPU. We measured on the team's
Windows PC (AMD Ryzen 7 6800H, 8 cores / 16 threads, 15.3 GB RAM, Python 3.11.9, fastembed 0.9.1,
onnxruntime 1.32.0, **CPU only**) with a 50-chunk sample. The PC also has an NVIDIA RTX 3050 Laptop
GPU (4 GB); it was not used, see "GPU" below. These are speed checks on one machine, not quality
benchmarks.

| Model (fastembed id) | Dims | Licence | One query | 50 chunks of ~80 tokens |
|---|---|---|---|---|
| `BAAI/bge-small-en-v1.5` (previous choice) | 384 | MIT | 5 ms | 0.8 s |
| `ibm-granite/granite-embedding-small-english-r2` | 384 | Apache-2.0 | 6 ms | 0.7 s |
| `google/embeddinggemma-300m` | 768 | Gemma terms, gated download | 16 ms | 2.3 s |
| `Qwen/Qwen3-Embedding-0.6B-Q` | 1024 | Apache-2.0 | 1,016 ms | 17.2 s |

Quality numbers published by the model authors (vendor numbers, not reproduced by us):

| Model | Source | MTEB-v2 retrieval | Code retrieval (CoIR) | Long docs (MLDR / LongEmbed) | Max input |
|---|---|---|---|---|---|
| bge-small-en-v1.5 | IBM granite model card table | 53.9 | 45.8 | 31.4 / 32.1 | 512 tokens |
| granite-embedding-small-english-r2 (47M params) | IBM granite model card table | 53.9 | 53.4 | 40.1 / 61.9 | 8,192 tokens |
| Qwen3-Embedding-0.6B | Qwen model card (MTEB eng v2 mean 70.70, retrieval 61.83) | 61.83 | — | — | 32K tokens |

Image + text models:

| Model | Dims | Licence | Speed on the same PC | Published result |
|---|---|---|---|---|
| CLIP ViT-B/32 (`Qdrant/clip-ViT-B-32-vision` / `-text`, previous choice) | 512 | MIT | 50 images/s | SigLIP 2 paper, Table 1, ViT-B/16 at 224 px: OpenAI CLIP COCO text→image R@1 33.1 |
| `google/siglip2-base-patch16-224` | 768 | Apache-2.0 | 10.4 images/s | Same table: SigLIP 2 COCO text→image R@1 52.1 |
| `google/embeddinggemma-2` (released 2026-09/10) | 768 | Apache-2.0 | not tested | Google's card: MTEB eng v2 68.46, MIEB lite 65.67 (vendor numbers) |

The CLIP row in the paper is ViT-B/16; our previous choice was the smaller ViT-B/32, so
the real gap to our old setup is at least as large.

## Decision

| Use | Model | Dims | Why |
|---|---|---|---|
| Text chunks, item vectors, text queries | `ibm-granite/granite-embedding-small-english-r2` via fastembed | 384 | Same speed as bge-small on CPU; equal on general retrieval and clearly ahead on code retrieval and long documents in the published table, which matches our docs-with-code and transcript content; 8,192-token input; Apache-2.0 |
| Images and frames, and text queries for image search | `google/siglip2-base-patch16-224` via fastembed (image + text towers) | 768 | Large published text→image retrieval gain over CLIP at the same model size; Apache-2.0; runs on CPU |
| Keyword | Qdrant BM25 scoring on a full-text index of chunk text (Qdrant ≥ 1.20) | — | No extra model; Qdrant recommends it over its BM25 sparse model. Fallback if the cluster is older than 1.20: fastembed `Qdrant/bm25` sparse vectors (tested: loads and runs) |

Rules:
- Text model and image model are stored per Qdrant collection in the Postgres table
  `vector_indexes` (03 section 3). The API checks that `/internal/embed` reports the same
  model ids and fails loudly otherwise.
- The worker L2-normalises every vector, document and query, before sending it to Qdrant.
  granite-small-r2's card says its outputs are not normalised. Qdrant normalises stored
  vectors for cosine; normalising queries ourselves removes any doubt.
- SigLIP 2's text tower truncates at 64 tokens. That is fine for search queries; image
  search never embeds long text.
- Changing a model means a new collection name (e.g. `chunks_v2`) and a full re-index
  from Postgres (`tools/reindex`). There is no in-place model swap.

## Measured search speed (2026-12-03, same PC, CPU)

| Step | Median | p95 |
|---|---|---|
| granite query vector (384) | 5.0 ms | 5.3 ms |
| SigLIP 2 text query vector (768) | 27.4 ms | 31.6 ms |
| Both, one search | 36.9 ms | 39.9 ms |

Ingestion: granite about 98 chunks/s (64 chunks of ~60 tokens), SigLIP 2 about 9 images/s.
Query embedding uses under 5 % of the 800 ms search budget, so the CPU is fast enough.

## GPU

Not needed for the targets above. `onnxruntime-gpu` 1.32.0 depends on CUDA 13 packages, and
CUDA 13 needs NVIDIA driver 580 or newer (NVIDIA CUDA release notes, Table 3). The PC has
driver 566.07 (CUDA 12.7), so GPU inference would first need a driver update. It would mainly
speed up image embedding during ingestion, or allow a larger text model such as
Qwen3-Embedding-0.6B.

## Rejected for now

| Model | Reason |
|---|---|
| Qwen3-Embedding-0.6B | Best published text scores in this group, but 1 s per query on our CPU breaks the 800 ms search target. Reconsider if the worker host has a GPU |
| EmbeddingGemma 2 | Newest option, one model for text, images, video and audio in one space (Apache-2.0). Not in fastembed 0.9.1 (needs PyTorch + sentence-transformers), not tested by us, and its scores are vendor numbers. Candidate for a later evaluation (D23) |
| EmbeddingGemma 300m | Slower than granite-small on CPU; Gemma licence and gated download |
| jina-embeddings-v3 | Non-commercial licence (CC BY-NC 4.0, per fastembed 0.9.1's model list) |
| Paid APIs (OpenAI, Gemini, Voyage) | Not needed; would add cost and send all saved content to a third party |

## Consequences

- Image vectors grow from 512 to 768 dimensions; image embedding is about 5 times slower
  than CLIP on CPU (10 vs 50 images/s measured). A reel produces at most 5 frames
  (05 section 4.4), so this is about 0.5 s per reel.
- First model download is about 1.7 GB in total (fastembed sizes: granite 0.18 GB,
  SigLIP 2 text 1.13 GB, SigLIP 2 image 0.37 GB). Cache the model directory on the
  worker host.
- On Windows, the SigLIP 2 tokenizer failed with `UnicodeDecodeError` until
  `PYTHONUTF8=1` was set. The worker runs on Linux/macOS per doc 11, but Windows members
  testing locally need this variable.
- Quality on *our* content is not yet measured. V28 in 15-open-decisions: 30 real queries
  against the team's saved items, granite-small vs bge-small and SigLIP 2 vs CLIP.

## Sources (read 2026-12-03)

- fastembed 0.9.1 source (`qdrant/fastembed` tag v0.9.1): model ids, dims, licences, sizes.
- Model cards: ibm-granite/granite-embedding-small-english-r2 (comparison table),
  Qwen/Qwen3-Embedding-0.6B (MTEB eng v2 table), google/siglip2-base-patch16-224,
  EmbeddingGemma 2 model card on ai.google.dev; Hugging Face model API for licence,
  gated status and dates.
- Tschannen et al., "SigLIP 2", arXiv 2502.14786, Table 1.
- Own measurements on 2026-12-03, script kept out of the repo (speed only).
