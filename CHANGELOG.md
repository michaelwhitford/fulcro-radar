# Changelog

## Unreleased

### Changed
- **Database-agnostic entity counting** - RADAR now uses nested Pathom resolution to count entities via existing `:entity/all` resolvers, removing all database-specific dependencies
- Renamed query keys from `:rad.diagnostic/*` to `:radar/*` (e.g., `:radar/report`, `:radar/overview`, `:radar/entities`)
- Simplified `wrap-env` options - only `:ui-ns` and optional `:config-extractor` needed

### Removed
- Removed `datalevin.clj` namespace - no longer needed
- Removed all database-specific detection code
- Removed `:radar/database` output (use `:radar/entity-counts` instead)
