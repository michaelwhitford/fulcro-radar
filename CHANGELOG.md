# Changelog

## Unreleased

### Changed
- **Simplified entity counting** - RADAR scans for `:entity/all` keys in the Pathom index
  - Returns `nil` counts when no `/all` resolvers found
  - No specific resolvers required
- Renamed query keys from `:rad.diagnostic/*` to `:radar/*`
- Simplified `wrap-env` options - `:ui-ns` and optional `:config-extractor`

### Added
- `find-available-all-keys` - scans index for `/all` patterns

### Removed
- Removed all database-specific code
- Removed count resolver and collection resolver scanning (simplified to just `/all`)
