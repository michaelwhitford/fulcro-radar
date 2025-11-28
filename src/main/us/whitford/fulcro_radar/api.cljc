(ns us.whitford.fulcro-radar.api
  "Pathom resolver for RAD application diagnostics.
   Provides runtime introspection for troubleshooting.
   
   CLJ: Resolvers and mutations for server-side diagnostics
   CLJS: Client state gathering and mutation to send to server"
  (:require
   [com.fulcrologic.fulcro.components :as comp]
   [com.fulcrologic.rad.attributes :as attr]
   #?@(:clj [[com.wsscode.pathom3.connect.operation :as pco]
             [com.fulcrologic.rad.form-options :as fo]
             [com.fulcrologic.rad.report-options :as ro]
             [mount.core :as mount]]
       :cljs [[com.fulcrologic.fulcro.mutations :as m]
              [com.fulcrologic.fulcro.application :as app]
              [com.fulcrologic.fulcro.algorithms.form-state :as fs]
              [com.fulcrologic.fulcro.ui-state-machines :as uism]
              [taoensso.timbre :as log]])))

;; ================================================================================
;; Configuration keys for wrap-env options
;; ================================================================================

(def config-key ::config)
(def connections-key ::connections)
(def databases-key ::databases)

;; ================================================================================
;; CLJ: Server-side resolvers and mutations
;; ================================================================================

#?(:clj
   (do
     ;; Client state atom - stores last received client diagnostic data
     (defonce client-state-atom (atom nil))

     (defn- get-db-info
       "Extract database info from env using configured database adapter.
        Expects env to have ::databases map with db values that support count operations."
       [env]
       (try
         (let [config (get env config-key)
               db-info-fn (:db-info-fn config)]
           (when db-info-fn
             (db-info-fn env)))
         (catch Exception e {:error (ex-message e)})))

     (defn- analyze-attributes
       "Analyze attributes from env."
       [env]
       (let [config (get env config-key)
             constraint-extractors (:constraint-extractors config {})
             key->attr (::attr/key->attribute env)
             attrs (vals key->attr)
             by-entity (group-by #(namespace (::attr/qualified-key %)) attrs)]
         {:count (count attrs)
          :entities
          (vec (for [[entity-ns entity-attrs] by-entity
                     :let [id-attr (first (filter ::attr/identity? entity-attrs))]]
                 {:name entity-ns
                  :fields (count entity-attrs)
                  :id-key (::attr/qualified-key id-attr)
                  :id-type (::attr/type id-attr)}))
          ;; Reference relationships between entities
          :references
          (vec (for [a attrs
                     :when (= :ref (::attr/type a))]
                 {:from (::attr/qualified-key a)
                  :to (or (::attr/target a) (::attr/targets a))
                  :cardinality (or (::attr/cardinality a) :one)}))
          ;; Enum definitions
          :enums
          (vec (for [a attrs
                     :when (::attr/enumerated-values a)]
                 {:attr (::attr/qualified-key a)
                  :values (::attr/enumerated-values a)
                  :labels (::attr/enumerated-labels a)
                  :cardinality (or (::attr/cardinality a) :one)}))
          ;; Validation constraints - use pluggable extractors for db-specific constraints
          :constraints
          (merge
           {:required (vec (for [a attrs :when (::attr/required? a)]
                             (::attr/qualified-key a)))}
           (reduce-kv
            (fn [m constraint-name extractor-fn]
              (let [results (vec (keep #(extractor-fn %) attrs))]
                (if (seq results)
                  (assoc m constraint-name results)
                  m)))
            {}
            constraint-extractors))
          :issues
          (vec (concat
                (for [a attrs
                      :when (and (= :ref (::attr/type a))
                                 (nil? (::attr/target a))
                                 (nil? (::attr/targets a)))]
                  (str (::attr/qualified-key a) " - ref missing target"))
                (for [a attrs
                      :when (and (not (::attr/identity? a))
                                 (nil? (::attr/identities a))
                                 (::attr/schema a))]
                  (str (::attr/qualified-key a) " - missing identities"))))}))

     (defn- count-entities
       "Count entities per type using configured entity counter."
       [env attrs-info]
       (try
         (let [config (get env config-key)
               entity-count-fn (:entity-count-fn config)]
           (when entity-count-fn
             (entity-count-fn env attrs-info)))
         (catch Exception _ nil)))

     (defn- get-mount-info []
       {:running (count (mount/running-states))
        :states (vec (sort (mount/running-states)))})

     (defn- get-ui-components
       "Discover RAD forms and reports from a UI namespace."
       [ui-ns]
       (try
         (require ui-ns)
         (let [publics (ns-publics ui-ns)
               analyze-component (fn [v]
                                   (when (var? v)
                                     (let [component (var-get v)
                                           opts (try (comp/component-options component) (catch Exception _ nil))]
                                       (when opts
                                         (cond
                                           (fo/id opts)
                                           {:type :form
                                            :name (str (symbol v))
                                            :title (fo/title opts)
                                            :route (fo/route-prefix opts)
                                            :id-key (some-> (fo/id opts) ::attr/qualified-key)
                                            :attributes (mapv ::attr/qualified-key (fo/attributes opts))
                                            :query (try (comp/get-query component) (catch Exception _ nil))}

                                           (ro/source-attribute opts)
                                           {:type :report
                                            :name (str (symbol v))
                                            :title (ro/title opts)
                                            :route (ro/route opts)
                                            :source (ro/source-attribute opts)
                                            :row-pk (some-> (ro/row-pk opts) ::attr/qualified-key)
                                            :columns (mapv ::attr/qualified-key (ro/columns opts))
                                            :query (try (comp/get-query component) (catch Exception _ nil))}

                                           (:query opts)
                                           {:type :component
                                            :name (str (symbol v))
                                            :query (try (comp/get-query component) (catch Exception _ nil))})))))]
           (->> (vals publics)
                (keep analyze-component)
                (sort-by :name)
                vec))
         (catch Exception _ [])))

     (defn- get-config-info
       "Extract configuration information from env or mounted config."
       [env]
       (try
         (let [radar-config (get env config-key)
               config-extractor (:config-extractor radar-config)]
           (if config-extractor
             (config-extractor env)
             ;; Default: try to find config from mount states
             (when-let [config-state (some #(when (re-find #"config$" %) %)
                                           (mount/running-states))]
               (let [config @(resolve (symbol (subs config-state 2)))]
                 {:http-port (get-in config [:org.httpkit.server/config :port])
                  :csrf-enabled? (get-in config [:ring.middleware/defaults-config :security :anti-forgery])}))))
         (catch Exception _ nil)))

     (defn build-overview
       "Build the diagnostic overview from Pathom env."
       [env]
       (let [config (get env config-key {})
             ui-ns (get config :ui-ns 'app.ui.root)
             mount-info (get-mount-info)
             db-info (get-db-info env)
             attrs-info (analyze-attributes env)
             entity-counts (count-entities env attrs-info)
             ui-components (get-ui-components ui-ns)
             config-info (get-config-info env)
             forms (filter #(= :form (:type %)) ui-components)
             reports (filter #(= :report (:type %)) ui-components)]
         {:rad.diagnostic/mount mount-info
          :rad.diagnostic/database db-info
          :rad.diagnostic/entities (:entities attrs-info)
          :rad.diagnostic/entity-counts entity-counts
          :rad.diagnostic/attr-count (:count attrs-info)
          :rad.diagnostic/references (:references attrs-info)
          :rad.diagnostic/enums (:enums attrs-info)
          :rad.diagnostic/constraints (:constraints attrs-info)
          :rad.diagnostic/config config-info
          :rad.diagnostic/issues (:issues attrs-info)
          :rad.diagnostic/forms forms
          :rad.diagnostic/reports reports
          :rad.diagnostic/summary
          (str "Mount: " (:running mount-info) " states, "
               (:count attrs-info) " attrs, "
               (count (:entities attrs-info)) " entities, "
               (count forms) " forms, "
               (count reports) " reports"
               (when (seq (:references attrs-info))
                 (str ", " (count (:references attrs-info)) " refs"))
               (when (seq (:enums attrs-info))
                 (str ", " (count (:enums attrs-info)) " enums"))
               (when (seq (:issues attrs-info))
                 (str ", " (count (:issues attrs-info)) " issues")))}))

     (defn format-overview
       "Format overview map as plain text for AI consumption."
       [{:rad.diagnostic/keys [mount database entities entity-counts forms reports 
                               references enums constraints config issues client-state]}]
       (with-out-str
         (println "# RAD Diagnostic\n")
         (println "## Mount:" (:running mount) "running")
         (doseq [s (:states mount)]
           (println " -" s))
         (when config
           (println "\n## Configuration")
           (when-let [port (:http-port config)]
             (println (format "- HTTP port: %d" port)))
           (when-let [paths (:database-paths config)]
             (doseq [[schema path] paths]
               (println (format "- Database %s: %s" schema path))))
           (when (:csrf-enabled? config)
             (println "- CSRF protection: enabled")))
         (when database
           (println "\n## Database")
           (if (:error database)
             (println "Error:" (:error database))
             (doseq [[schema info] database]
               (if (:error info)
                 (println (format "%s: %s" schema (:error info)))
                 (println (format "%s: %s" schema 
                                  (clojure.string/join ", " 
                                                       (for [[k v] info] (str (name k) "=" v)))))))))
         (println "\n## Entities")
         (doseq [{:keys [name fields id-key id-type]} entities]
           (println (format "- %s: %d fields, id=%s (%s), %s records"
                            name fields id-key id-type
                            (or (get entity-counts name) "?"))))
         (when (seq references)
           (println "\n## Relationships")
           (doseq [{:keys [from to cardinality]} references]
             (println (format "- %s -> %s (cardinality: %s)" from to cardinality))))
         (when (seq enums)
           (println "\n## Enums")
           (doseq [{:keys [attr values cardinality]} enums]
             (println (format "- %s: %s%s" 
                              attr 
                              (vec values)
                              (if (= :many cardinality) " [many]" "")))))
         (when (and constraints (some seq (vals constraints)))
           (println "\n## Constraints")
           (doseq [[constraint-name constraint-values] (sort-by key constraints)
                   :when (seq constraint-values)]
             (println (str (name constraint-name) ": " 
                           (if (every? map? constraint-values)
                             (mapv :attr constraint-values)
                             (vec constraint-values))))))
         (when (seq forms)
           (println "\n## Forms (Server)")
           (doseq [{:keys [name title route id-key attributes]} forms]
             (println (format "- %s \"%s\" /%s" name title route))
             (println (format "  id: %s, fields: %s" id-key (vec attributes)))))
         (when (seq reports)
           (println "\n## Reports (Server)")
           (doseq [{:keys [name title route source row-pk columns]} reports]
             (println (format "- %s \"%s\" /%s" name title route))
             (println (format "  source: %s, pk: %s, columns: %s" source row-pk (vec columns)))))
         (when client-state
           (println "\n## Client State (received:" (:received-at client-state) ")")
           (when-let [active (:active-remotes client-state)]
             (println "Active remotes:" (if (seq active) (vec active) "none")))
           (when-let [client-forms (:forms client-state)]
             (when (seq client-forms)
               (println "\n### Active Forms")
               (doseq [{:keys [ident fields dirty? complete?]} client-forms]
                 (println (format "- %s dirty=%s complete=%s fields=%s" 
                                  ident dirty? complete? (vec fields))))))
           (when-let [client-reports (:reports client-state)]
             (when (seq client-reports)
               (println "\n### Active Reports")
               (doseq [{:keys [report-id row-count current-page page-count busy?]} client-reports]
                 (println (format "- %s rows=%d page=%s/%s busy=%s"
                                  report-id row-count current-page page-count busy?)))))
           (when-let [routers (:routers client-state)]
             (when (seq routers)
               (println "\n### Routers")
               (doseq [{:keys [router-id current-route]} routers]
                 (println (format "- %s -> %s" router-id current-route)))))
           (when-let [asms (:state-machines client-state)]
             (when (seq asms)
               (println "\n### State Machines")
               (doseq [{:keys [asm-id active-state]} asms]
                 (println (format "- %s state=%s" asm-id active-state))))))
         (when (seq issues)
           (println "\n## Issues")
           (doseq [issue issues]
             (println "-" issue)))))

     (pco/defresolver diagnostic-resolver
       "Resolver that provides RAD application diagnostics."
       [env _]
       {:com.wsscode.pathom3.connect.operation/output
        [:rad.diagnostic/overview
         :rad.diagnostic/mount
         :rad.diagnostic/database
         :rad.diagnostic/entities
         :rad.diagnostic/entity-counts
         :rad.diagnostic/attr-count
         :rad.diagnostic/references
         :rad.diagnostic/enums
         :rad.diagnostic/constraints
         :rad.diagnostic/config
         :rad.diagnostic/forms
         :rad.diagnostic/reports
         :rad.diagnostic/issues
         :rad.diagnostic/summary
         :rad.diagnostic/report]}
       (let [overview (build-overview env)
             overview-with-client (assoc overview :rad.diagnostic/client-state @client-state-atom)]
         (assoc overview-with-client
                :rad.diagnostic/report (format-overview overview-with-client)
                :rad.diagnostic/overview overview-with-client)))

     (pco/defmutation submit-client-diagnostic
       "Mutation to receive client-side diagnostic data from the frontend."
       [{:keys [state-summary forms reports router active-remotes timestamp] :as params}]
       {:com.wsscode.pathom3.connect.operation/output [:rad.diagnostic/client-received?]}
       (reset! client-state-atom (assoc params :received-at (java.util.Date.)))
       {:rad.diagnostic/client-received? true})

     (pco/defresolver client-state-resolver
       "Resolver that returns the last received client state."
       [_ _]
       {:com.wsscode.pathom3.connect.operation/output [:rad.diagnostic/client-state]}
       {:rad.diagnostic/client-state @client-state-atom})

     (def resolvers 
       "Vector of all RADAR resolvers to include in your Pathom processor."
       [diagnostic-resolver client-state-resolver submit-client-diagnostic])

     (defn wrap-env
       "Middleware to add RADAR configuration to the pathom environment.
        
        Options map supports:
        - :ui-ns - Symbol of UI namespace to scan for forms/reports (default: 'app.ui.root)
        - :db-info-fn - Function (fn [env]) -> {:schema-key {:stat value ...}}
        - :entity-count-fn - Function (fn [env attrs-info]) -> {\"entity-name\" count}
        - :config-extractor - Function (fn [env]) -> {:http-port ... :database-paths ...}
        - :constraint-extractors - Map of {:constraint-name (fn [attr]) -> value-or-nil}"
       [handler options]
       (fn [env]
         (handler (assoc env config-key options))))))

;; ================================================================================
;; CLJS: Client-side state gathering and mutation
;; ================================================================================

#?(:cljs
   (do
     (defn- get-form-states
       "Extract form state information from the app database."
       [state-map]
       (let [form-configs (get state-map :com.fulcrologic.fulcro.algorithms.form-state/forms-by-ident {})]
         (->> form-configs
              (map (fn [[ident config]]
                     (let [entity (get-in state-map ident)
                           pristine (:com.fulcrologic.fulcro.algorithms.form-state/pristine-state config)]
                       {:ident ident
                        :fields (vec (:com.fulcrologic.fulcro.algorithms.form-state/fields config))
                        :complete? (:com.fulcrologic.fulcro.algorithms.form-state/complete? config)
                        :dirty? (not= entity pristine)
                        :subforms (vec (keys (:com.fulcrologic.fulcro.algorithms.form-state/subforms config)))})))
              (into []))))

     (defn- get-report-states
       "Extract report state information from the app database."
       [state-map]
       (let [reports (get state-map :com.fulcrologic.rad.report/id {})]
         (->> reports
              (map (fn [[report-id report-data]]
                     {:report-id report-id
                      :row-count (count (:ui/current-rows report-data))
                      :current-page (:ui/current-page report-data)
                      :page-count (:ui/page-count report-data)
                      :busy? (:ui/busy? report-data)
                      :parameters (:ui/parameters report-data)}))
              (into []))))

     (defn- get-router-state
       "Extract routing information from the app database."
       [state-map]
       (let [routers (get state-map :com.fulcrologic.fulcro.routing.dynamic-routing/id {})]
         (->> routers
              (map (fn [[router-id router-data]]
                     {:router-id router-id
                      :current-route (:current-route router-data)}))
              (into []))))

     (defn- get-asm-states
       "Extract UI state machine information."
       [state-map]
       (let [asms (get state-map :com.fulcrologic.fulcro.ui-state-machines/asm-id {})]
         (->> asms
              (map (fn [[asm-id asm-data]]
                     {:asm-id asm-id
                      :state-machine-id (:com.fulcrologic.fulcro.ui-state-machines/state-machine-id asm-data)
                      :active-state (:com.fulcrologic.fulcro.ui-state-machines/active-state asm-data)}))
              (into []))))

     (defn gather-client-state
       "Gather comprehensive client state for diagnostic purposes."
       [fulcro-app]
       (let [state-map (app/current-state fulcro-app)]
         {:timestamp (js/Date.)
          :forms (get-form-states state-map)
          :reports (get-report-states state-map)
          :routers (get-router-state state-map)
          :state-machines (get-asm-states state-map)
          :state-summary {:table-count (count state-map)
                          :top-keys (vec (take 20 (keys state-map)))}}))

     ;; Mutation to send client state to backend (matches server-side mutation)
     (m/defmutation submit-client-diagnostic [params]
       (remote [env] true))

     (defn send-diagnostic!
       "Gather client state and send to backend for diagnostic report."
       [fulcro-app]
       (let [client-state (gather-client-state fulcro-app)]
         (log/info "Sending client diagnostic to server")
         (comp/transact! fulcro-app [(submit-client-diagnostic client-state)])))

     (defn log-diagnostic!
       "Log client diagnostic state to console without sending to server."
       [fulcro-app]
       (let [client-state (gather-client-state fulcro-app)]
         (log/info "Client Diagnostic State:" client-state)
         client-state))))
