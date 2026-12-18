# Fortnite endpoint intelligence

A static catalogue of Fortnite, Epic and EOS routes built from public
documentation and public client code. No request is sent to Epic to build it.
Every entry names its source.

The canonical catalogue is now the v2 file in
[`endpoint-catalog-v2/endpoint_catalog.json`](../endpoint-catalog-v2/endpoint_catalog.json)
with 1056 entries. This folder holds the first catalogue (1024 entries) and the
parsers that build it.

## Files

| File | What it is |
| --- | --- |
| `endpoint_catalog.json` | The v1 catalogue: 1024 entries (807 HTTP routes and 217 profile operations) |
| `ENDPOINT_CATALOG.md` | The same catalogue in readable form |
| `index.html` | Search and filter page; open it in a browser next to the JSON |
| `ENDPOINT_STATISTICS.md` | Counts, source breakdown and gaps |
| `UNKNOWN_ENDPOINTS.md` | Entries with thin evidence |
| `LOGIN_REQUIRED_ENDPOINTS.md` | Entries that need an account token |
| `NEW_SOURCES_ENDPOINTS.md` | Entries merged from other public repositories |
| `tools/` | Parsers and report builders |
| `sources.txt` | Public repositories the parsers read |

## How the v1 catalogue is built

The parsers read local clones and write local files:

- `tools/parse_repo.py` reads the endpoint documentation repository.
- `tools/collect_external.py` reads the repositories in `sources.txt`.
- `tools/merge_external.py`, `tools/merge_agents.py` and
  `tools/merge_eos_batch.py` merge entries and keep ids unique.
- `tools/build_reports.py` and `tools/build_login_report.py` write the reports.

`.github/workflows/endpoint-catalog.yml` runs these steps by hand from `main`
and commits the changed files back to `main`. It is manual only.

For the canonical v2 catalogue and its rebuild step, see
[`docs/endpoints.md`](../docs/endpoints.md).
