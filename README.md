# Fulcro RADAR

**R**AD **A**pplication **D**iagnostics **A**nd **R**eporting

A diagnostic library for Fulcro RAD applications that provides runtime introspection for AI assistants, developers, and debugging tools.

## Features

- **Database-agnostic** - Uses nested Pathom resolution to count entities via existing resolvers
- **Zero-configuration** - Works out-of-the-box with any RAD database adapter
- **Server-side diagnostics** via Pathom3 resolvers
- **Client-side state gathering** for Fulcro applications
- **Formatted text reports** optimized for AI consumption
- **Structured data** for programmatic access

## Installation

Add to your `deps.edn`:

```clojure
{:deps {us.whitford/fulcro-radar {:git/url "https://github.com/michaelwhitford/fulcro-radar"
                                   :git/sha "<LATEST_SHA>"}}}
```

## Quick Start

### 1. Add the environment wrapper to your parser

```clojure
(ns myapp.server.parser
  (:require
    [com.fulcrologic.rad.pathom3 :as pathom3]
    [com.fulcrologic.rad.attributes :as attr]
    [com.fulcrologic.rad.form :as form]
    [us.whitford.fulcro-radar.api :as radar]
    [myapp.model :as model]))

(defstate parser
  :start
  (let [env-middleware (-> (attr/wrap-env model/all-attributes)
                           (form/wrap-env save-middleware delete-middleware)
                           ;; Your database adapter middleware here
                           (db/wrap-env ...)
                           ;; Add RADAR - that's it!
                           (radar/wrap-env {:ui-ns 'myapp.ui.root}))]
    (pathom3/new-processor config env-middleware []
                           [automatic-resolvers
                            form/resolvers
                            radar/resolvers])))  ;; Include RADAR resolvers
```

### 2. Query the diagnostic report

```clojure
;; Get formatted text report (good for AI assistants)
(parser {} [:radar/report])

;; Get structured overview data
(parser {} [:radar/overview])

;; Get specific sections
(parser {} [:radar/entities
            :radar/references
            :radar/enums
            :radar/constraints
            :radar/entity-counts])

;; Introspect the Pathom environment (useful for debugging)
(parser {} [:radar/pathom-env])
```

The `:radar/pathom-env` resolver returns environment introspection data:
- `:env-keys` - All keys present in the Pathom environment
- `:index-oir-keys` - Resolver output keys (what data is queryable)
- `:index-resolver-keys` - Resolver names
- `:attr-keys` - RAD attribute keys
- `:has-parser?`, `:has-config?` - Environment feature flags

### 3. (Optional) Send client state from frontend

```clojure
(ns myapp.client
  (:require [us.whitford.fulcro-radar.api :as radar]))

;; Send client state to server for inclusion in report
(radar/send-diagnostic! app)

;; Or just log locally
(radar/log-diagnostic! app)
```

## How It Works

RADAR scans the **Pathom index** for `:entity/all` resolver keys. If found, it queries them and counts the results. Otherwise, returns `nil` counts.

No specific resolvers are required - works with whatever you have!

## Report Sections

| Section | Description |
|---------|-------------|
| **Mount** | Running mount states |
| **Configuration** | HTTP port, CSRF status |
| **Entities** | Entity types, field counts, ID types, record counts |
| **Relationships** | Reference attributes between entities |
| **Enums** | Enumerated attributes with allowed values |
| **Constraints** | Required fields |
| **Forms** | RAD forms with routes and attributes |
| **Reports** | RAD reports with sources and columns |
| **Client State** | Active forms, reports, routers, state machines |
| **Issues** | Detected configuration problems |

## Example Output

```
# RAD Diagnostic

## Mount: 5 running
 - #'app.server.config/config
 - #'app.server.database/connections
 - #'app.server.parser/parser

## Configuration
- HTTP port: 3001
- CSRF protection: enabled

## Entities
- account: 8 fields, id=:account/id (:uuid), 2 records
- item: 6 fields, id=:item/id (:uuid), 2 records
- person: 5 fields, id=:person/id (:long), 2 records

## Relationships
- :item/category -> :category/id (cardinality: :one)

## Enums
- :account/role: [:admin :user :guest]
- :account/permissions: [:read :write :execute] [many]

## Constraints
required: [:account/name :account/email]

## Forms (Server)
- app.ui.root/AccountForm "Edit Account" /account
  id: :account/id, fields: [:account/name :account/email]

## Reports (Server)
- app.ui.root/AccountList "All Accounts" /accounts
  source: :account/all, pk: :account/id, columns: [:account/name :account/email]
```

## Configuration Options

```clojure
(radar/wrap-env handler
  {:ui-ns 'myapp.ui.root        ;; UI namespace to scan for forms/reports
   :config-extractor custom-fn  ;; Optional: custom config extraction
   })
```



## License

MIT License
