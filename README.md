# Fulcro RADAR

**R**AD **A**pplication **D**iagnostics **A**nd **R**eporting

A diagnostic library for Fulcro RAD applications that provides runtime introspection for AI assistants, developers, and debugging tools.

## Features

- **Server-side diagnostics** via Pathom3 resolvers
- **Client-side state gathering** for Fulcro applications
- **Environment wrapper** for easy integration (similar to database adapters)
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
                           ;; Add RADAR diagnostics
                           (radar/wrap-env {:ui-ns 'myapp.ui.root}))]
    (pathom3/new-processor config env-middleware []
                           [automatic-resolvers
                            form/resolvers
                            radar/resolvers])))  ;; Include RADAR resolvers
```

### 2. Query the diagnostic report

```clojure
;; Get formatted text report (good for AI assistants)
(parser {} [:rad.diagnostic/report])

;; Get structured overview data
(parser {} [:rad.diagnostic/overview])

;; Get specific sections
(parser {} [:rad.diagnostic/entities
            :rad.diagnostic/references
            :rad.diagnostic/enums
            :rad.diagnostic/constraints])
```

### 3. (Optional) Send client state from frontend

```clojure
(ns myapp.client
  (:require [us.whitford.fulcro-radar.api :as radar]))

;; Send client state to server for inclusion in report
(radar/send-diagnostic! app)

;; Or just log locally
(radar/log-diagnostic! app)
```

## Report Sections

The diagnostic report includes:

| Section | Description |
|---------|-------------|
| **Mount** | Running mount states |
| **Configuration** | HTTP port, database paths, CSRF status |
| **Database** | Datom counts, schema attributes |
| **Entities** | Entity types, field counts, ID types, record counts |
| **Relationships** | Reference attributes between entities |
| **Enums** | Enumerated attributes with allowed values |
| **Constraints** | Required fields, unique constraints, native IDs |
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
- Database :main: data/main-db
- CSRF protection: enabled

## Database
:main: 42 datoms, 23 schema attrs

## Entities
- account: 8 fields, id=:account/id (:uuid), 2 records
- item: 6 fields, id=:item/id (:uuid), 2 records

## Relationships
- :item/category -> :category/id (cardinality: :one)

## Enums
- :account/role: [:admin :user :guest]
- :account/permissions: [:read :write :execute] [many]

## Constraints
Required: [:account/name :account/email]
Unique: [:account/email]

## Forms (Server)
- app.ui.root/AccountForm "Edit Account" /account
  id: :account/id, fields: [:account/name :account/email]

## Reports (Server)
- app.ui.root/AccountList "All Accounts" /accounts
  source: :account/all, pk: :account/id, columns: [:account/name :account/email]
```

## Database Adapter Integration

RADAR can integrate with database adapters to provide database-specific diagnostics. Pass connection information via the options map:

```clojure
(radar/wrap-env {:ui-ns 'myapp.ui.root
                 :connections-fn (fn [env] (:connections env))
                 :db-fn datalevin.core/db})
```

## License

MIT License
