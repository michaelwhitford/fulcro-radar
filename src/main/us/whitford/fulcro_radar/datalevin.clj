(ns us.whitford.fulcro-radar.datalevin
  "Datalevin database adapter for RADAR diagnostics.
   Provides database-specific information extraction."
  (:require
   [us.whitford.fulcro-radar.api :as radar]
   [com.fulcrologic.rad.attributes :as attr]))

(def datalevin-options-ns "us.whitford.fulcro.rad.database-adapters.datalevin-options")

(defn- get-datalevin-option [attr option-key]
  (get attr (keyword datalevin-options-ns (name option-key))))

(defn make-db-info-fn
  "Creates a db-info function for Datalevin connections.
   
   `connections-key` - Key in env where connections map is stored
   `db-fn` - Function to get db from connection (e.g., datalevin.core/db)
   `count-datoms-fn` - Function to count datoms (e.g., datalevin.core/count-datoms)
   `schema-fn` - Function to get schema (e.g., datalevin.core/schema)"
  [{:keys [connections-key db-fn count-datoms-fn schema-fn]
    :or {connections-key :connections}}]
  (fn [env]
    (when-let [conns (get env connections-key)]
      (into {}
            (for [[schema-key conn] conns
                  :when conn]
              (try
                (let [db (db-fn conn)
                      schema-count (count (schema-fn conn))]
                  [schema-key {:datoms (count-datoms-fn db nil nil nil)
                               :schema-attrs schema-count}])
                (catch Exception _ [schema-key {:error "Could not read"}])))))))

(defn make-entity-count-fn
  "Creates an entity count function for Datalevin.
   
   `connections-key` - Key in env where connections map is stored  
   `db-fn` - Function to get db from connection
   `query-fn` - Datalevin query function (datalevin.core/q)"
  [{:keys [connections-key db-fn query-fn]
    :or {connections-key :connections}}]
  (fn [env attrs-info]
    (when-let [conn (get-in env [connections-key :main])]
      (let [db (db-fn conn)
            key->attr (::attr/key->attribute env)]
        (into {}
              (for [{:keys [name id-key]} (:entities attrs-info)
                    :when id-key
                    :let [attr (get key->attr id-key)
                          native? (get-datalevin-option attr :native-id?)
                          count-key (if native?
                                      (some #(when (and (= name (namespace (::attr/qualified-key %)))
                                                        (not (::attr/identity? %)))
                                               (::attr/qualified-key %))
                                            (vals key->attr))
                                      id-key)]]
                [name (when count-key
                        (count (query-fn (list :find '?e :where ['?e count-key '_]) db)))]))))))

(defn make-config-extractor
  "Creates a config extractor for Datalevin applications.
   
   `config-key` - Key in env or mount state name pattern"
  [{:keys [datalevin-config-key]
    :or {datalevin-config-key :us.whitford.fulcro.rad.database-adapters.datalevin/databases}}]
  (fn [env]
    (try
      (require 'mount.core)
      (let [mount-running ((resolve 'mount.core/running-states))
            config-state (some #(when (re-find #"config$" %) %) mount-running)
            config (when config-state @(resolve (symbol (subs config-state 2))))]
        (when config
          {:http-port (get-in config [:org.httpkit.server/config :port])
           :database-paths (into {}
                                 (for [[k v] (get config datalevin-config-key)]
                                   [k (:database-path v)]))
           :csrf-enabled? (get-in config [:ring.middleware/defaults-config :security :anti-forgery])}))
      (catch Exception _ nil))))

(defn unique-constraint-extractor
  "Extracts unique constraints from Datalevin attribute schema."
  [attr]
  (let [dlo-schema (get-datalevin-option attr :attribute-schema)]
    (when-let [unique-type (get-in dlo-schema [:db/unique])]
      {:attr (::attr/qualified-key attr)
       :unique-type unique-type})))

(defn native-id-extractor
  "Extracts native-id attributes."
  [attr]
  (when (get-datalevin-option attr :native-id?)
    (::attr/qualified-key attr)))

(defn make-radar-options
  "Creates RADAR options configured for Datalevin.
   
   Options:
   - :ui-ns - Symbol of UI namespace (default: 'app.ui.root)
   - :connections-key - Key in env for connections (default: :connections)
   - :db-fn - Function to get db from connection (required)
   - :query-fn - Datalevin query function (required)
   - :count-datoms-fn - Function to count datoms (required)
   - :schema-fn - Function to get schema (required)"
  [{:keys [ui-ns connections-key db-fn query-fn count-datoms-fn schema-fn]
    :or {ui-ns 'app.ui.root
         connections-key :connections}
    :as opts}]
  {:ui-ns ui-ns
   :db-info-fn (make-db-info-fn opts)
   :entity-count-fn (make-entity-count-fn opts)
   :config-extractor (make-config-extractor opts)
   :constraint-extractors {:unique unique-constraint-extractor
                           :native-ids native-id-extractor}})

(defn wrap-env
  "Convenience wrapper that combines Datalevin configuration with RADAR.
   
   Example:
   ```clojure
   (require '[datalevin.core :as d])
   
   (radar-dl/wrap-env handler
     {:ui-ns 'myapp.ui.root
      :connections-key :connections
      :db-fn d/db
      :query-fn d/q  
      :count-datoms-fn d/count-datoms
      :schema-fn d/schema})
   ```"
  [handler options]
  (radar/wrap-env handler (make-radar-options options)))
