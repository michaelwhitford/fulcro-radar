# AGENTS.md - Fulcro RADAR

This app should be used as a library from a fulcro-rad application.

There is a test application that uses this library checked out at /Users/mwhitford/src/datalevin-test-app

Use a single PLAN.md for planning. Use a single CHANGELOG.md for changes.

## REPL Setup (for consuming apps)

Setup parser once per session (auto-discovers namespace via mount):

```clojure
(require '[us.whitford.fulcro-radar.api :as radar])
(def p (radar/get-parser))
```

Quick status check:

```clojure
(-> (p {} [:radar/overview]) :radar/overview :radar/summary)
```

## Build & Test Commands

- **Run all tests:** `clojure -M:run-tests`
- **Run single test:** `clojure -M:run-tests --focus us.whitford.fulcro-radar.api-test/wrap-env-test`
- **Lint command:** `clj-kondo --lint .`
- **Check outdated deps:** `clojure -M:outdated`

## Code Style

- **Namespaces:** Use `us.whitford.fulcro-radar.*` prefix. Prefer `:require` with `:as` aliases over `:use`.
- **Imports:** Group requires: clojure.core libs first, then external deps, then project namespaces. Use reader conditionals `#?(:clj [...] :cljs [...])` for platform-specific requires.
- **Naming:** Use kebab-case for functions/vars, `defonce` for stateful atoms, prefix private fns with `-`.
- **Types:** This is a `.cljc` cross-platform library. Use `#?(:clj ...)` / `#?(:cljs ...)` for platform code.
- **Error handling:** Wrap potentially failing operations in `try/catch`, return `{:error (ex-message e)}` maps.
- **Formatting:** 2-space indentation, align map values, max ~100 char lines.
- **Tests:** Use `clojure.test` with `deftest`, `testing`, and `is`. Test file mirrors src structure in `src/test/`.
- **Docstrings:** Required for public functions. Describe purpose, params, and return value.
- **Dependencies:** Fulcro RAD ecosystem (pathom3, fulcro, fulcro-rad), mount for state, timbre for logging.
