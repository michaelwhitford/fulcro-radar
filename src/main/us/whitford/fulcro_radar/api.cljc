(ns us.whitford.fulcro-radar.api
  "Pathom resolver for RAD application diagnostics.
   Provides runtime introspection for troubleshooting.

   CLJ: Resolvers and mutations for server-side diagnostics
   CLJS: Client state gathering and mutation to send to server

   RADAR discovers available resolvers from the Pathom index at runtime,
   making it completely database-agnostic."
  (:require
   [com.fulcrologic.fulcro.components :as comp]
   [com.fulcrologic.rad.attributes :as attr]
   #?@(:clj [[com.wsscode.pathom3.connect.operation :as pco]
             [com.wsscode.pathom3.connect.indexes :as pci]
             [com.wsscode.pathom3.interface.eql :as p.eql]
             [com.fulcrologic.rad.form-options :as fo]
             [com.fulcrologic.rad.report-options :as ro]
             [mount.core :as mount]
             [clojure.pprint]
             [clojure.string :as str]]
       :cljs [[com.fulcrologic.fulcro.mutations :as m]
              [com.fulcrologic.fulcro.application :as app]
              [com.fulcrologic.fulcro.algorithms.form-state :as fs]
              [com.fulcrologic.fulcro.ui-state-machines :as uism]
              [taoensso.timbre :as log]])))

;; ================================================================================
;; Configuration keys for wrap-env options
;; ================================================================================

(def config-key ::config)

;; ================================================================================
;; CLJ: Server-side resolvers and mutations
;; ================================================================================

#?(:clj
   (do
     ;; Client state atom - stores last received client diagnostic data
     (defonce client-state-atom (atom nil))

     ;; ================================================================================
     ;; Attribute Analysis
     ;; ================================================================================

     (defn- analyze-attributes
       "Analyze attributes from env."
       [env]
       (let [key->attr (::attr/key->attribute env)
             ;; Filter out nil keys and attrs without qualified-keys
             attrs (->> key->attr
                       (remove (fn [[k v]] (nil? k)))
                       (map second)
                       (filter ::attr/qualified-key))
             by-entity (group-by #(namespace (::attr/qualified-key %)) attrs)]
         {:count (count attrs)
          :entities
          (vec (for [[entity-ns entity-attrs] by-entity
                     :let [id-attr (first (filter ::attr/identity? entity-attrs))
                           attr-keys (mapv ::attr/qualified-key entity-attrs)]]
                 {:name entity-ns
                  :fields (count entity-attrs)
                  :id-key (::attr/qualified-key id-attr)
                  :id-type (::attr/type id-attr)
                  :attributes attr-keys}))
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
          ;; Validation constraints
          :constraints
          {:required (vec (for [a attrs :when (::attr/required? a)]
                            (::attr/qualified-key a)))}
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

     ;; ================================================================================
     ;; Entity Counting via Pathom Resolution
     ;; ================================================================================

     (defn- find-available-all-keys
       "Scan the Pathom index for :entity/all resolver keys.
        Returns a set of keys ending in '/all' (e.g., #{:account/all :person/all})."
       [env]
       (let [index-oir (:com.wsscode.pathom3.connect.indexes/index-oir env)]
         (when index-oir
           (->> (keys index-oir)
                (filter #(and (keyword? %)
                             (= "all" (name %))))
                (into #{})))))

     (defn- all-key
       "Convert an identity key to its :entity/all resolver output key.
        e.g., :account/id -> :account/all"
       [id-key]
       (when id-key
         (keyword (namespace id-key) "all")))

     (defn- count-entities
       "Count entities by querying :entity/all resolvers found in the Pathom index.
        Returns nil counts for entities without matching resolvers."
       [env attrs-info]
       (try
         (let [available-all-keys (find-available-all-keys env)
               ;; Only query /all keys that exist in the index
               all-keys (vec (keep (fn [{:keys [id-key]}]
                                    (let [ak (all-key id-key)]
                                      (when (contains? available-all-keys ak)
                                        ak)))
                                  (:entities attrs-info)))]
           (if (seq all-keys)
             ;; Query available /all resolvers and count results
             (let [results (p.eql/process env all-keys)]
               (into {}
                     (for [{:keys [name id-key]} (:entities attrs-info)
                           :let [ak (all-key id-key)
                                 entities (get results ak)]]
                       [name (when (sequential? entities) (count entities))])))
             ;; No /all resolvers found - return nil counts
             (into {}
                   (for [{:keys [name]} (:entities attrs-info)]
                     [name nil]))))
         (catch Exception _ nil)))

     ;; ================================================================================
     ;; Mount & Config Detection
     ;; ================================================================================

     (defn- get-mount-info []
       {:running (count (mount/running-states))
        :states (vec (sort (mount/running-states)))})

     (defn get-parser
       "Find and return the parser from mount states.
        Searches running mount states for one containing 'parser'.
        Returns the dereferenced parser function ready for use.
        
        Usage in REPL:
        ```clojure
        (require '[us.whitford.fulcro-radar.api :as radar])
        (def p (radar/get-parser))
        (p {} [:radar/overview])
        ```"
       []
       (when-let [parser-state (->> (mount/running-states)
                                    (filter #(str/includes? % "parser"))
                                    first)]
         @(-> parser-state (subs 2) symbol resolve)))

     (defn- get-config-info
       "Extract configuration information from mounted config state."
       [env]
       (try
         (let [radar-config (get env config-key)
               config-extractor (:config-extractor radar-config)]
           (if config-extractor
             (config-extractor env)
             ;; Auto-detect from mount states
             (when-let [config-state (some #(when (re-find #"config$" %) %)
                                           (mount/running-states))]
               (let [config @(resolve (symbol (subs config-state 2)))]
                 {:http-port (get-in config [:org.httpkit.server/config :port])
                  :csrf-enabled? (get-in config [:ring.middleware/defaults-config :security :anti-forgery])}))))
         (catch Exception _ nil)))

     ;; ================================================================================
     ;; UI Component Discovery
     ;; ================================================================================

     (defn- find-ui-namespaces
       "Find all namespaces under a given UI namespace prefix.
        E.g., 'myapp.ui.root -> finds myapp.ui.* namespaces"
       [ui-ns]
       (try
         (let [ui-ns-str (str ui-ns)
               ui-prefix (subs ui-ns-str 0 (str/last-index-of ui-ns-str "."))]
           (->> (all-ns)
                (map ns-name)
                (filter #(str/starts-with? (str %) ui-prefix))
                (into [])))
         (catch Exception _ [ui-ns])))

     (defn- get-ui-components
       "Discover RAD forms and reports from UI namespaces.
        Scans the provided ui-ns and all related namespaces under the same prefix."
       [ui-ns]
       (try
         (let [ui-namespaces (find-ui-namespaces ui-ns)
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
           ;; Scan all UI namespaces
           (->> ui-namespaces
                (mapcat (fn [ns-sym]
                          (try
                            (require ns-sym)
                            (->> (ns-publics ns-sym)
                                 vals
                                 (keep analyze-component))
                            (catch Exception _ []))))
                (sort-by :name)
                vec))
         (catch Exception _ [])))

     ;; ================================================================================
     ;; Overview Building
     ;; ================================================================================

     (defn build-overview
       "Build the diagnostic overview from Pathom env."
       [env]
       (let [config (get env config-key {})
             ui-ns (get config :ui-ns 'app.ui.root)
             ;; Derive app-ns from ui-ns: us.whitford.facade.ui.root -> us.whitford.facade
             app-ns (when ui-ns
                      (let [ui-ns-str (str ui-ns)
                            ui-idx (str/index-of ui-ns-str ".ui")]
                        (when ui-idx
                          (symbol (subs ui-ns-str 0 ui-idx)))))
             mount-info (get-mount-info)
             attrs-info (analyze-attributes env)
             entity-counts (count-entities env attrs-info)
             ui-components (get-ui-components ui-ns)
             config-info (get-config-info env)
             forms (filter #(= :form (:type %)) ui-components)
             reports (filter #(= :report (:type %)) ui-components)]
         {:radar/mount mount-info
          :radar/app-ns app-ns
          :radar/entities (:entities attrs-info)
          :radar/entity-counts entity-counts
          :radar/attr-count (:count attrs-info)
          :radar/references (:references attrs-info)
          :radar/enums (:enums attrs-info)
          :radar/constraints (:constraints attrs-info)
          :radar/config config-info
          :radar/issues (:issues attrs-info)
          :radar/forms forms
          :radar/reports reports
          :radar/summary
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

     ;; ================================================================================
     ;; Report Formatting
     ;; ================================================================================

     (defn format-overview
       "Format overview map as plain text for AI consumption."
       [{:radar/keys [mount entities entity-counts forms reports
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
           (when (:csrf-enabled? config)
             (println "- CSRF protection: enabled")))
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
             (println (str (name constraint-name) ": " (vec constraint-values)))))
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

     ;; ================================================================================
     ;; Resolvers
     ;; ================================================================================

     (pco/defresolver diagnostic-resolver
       "Resolver that provides RAD application diagnostics."
       [env _]
       {:com.wsscode.pathom3.connect.operation/output
        [:radar/overview
         :radar/mount
         :radar/entities
         :radar/entity-counts
         :radar/attr-count
         :radar/references
         :radar/enums
         :radar/constraints
         :radar/config
         :radar/forms
         :radar/reports
         :radar/issues
         :radar/summary
         :radar/report]}
       (let [overview (build-overview env)
             overview-with-client (assoc overview :radar/client-state @client-state-atom)]
         (assoc overview-with-client
                :radar/report (format-overview overview-with-client)
                :radar/overview overview-with-client)))

     (pco/defmutation submit-client-diagnostic
       "Mutation to receive client-side diagnostic data from the frontend."
       [{:keys [state-summary forms reports router active-remotes timestamp] :as params}]
       {:com.wsscode.pathom3.connect.operation/output [:radar/client-received?]}
       (reset! client-state-atom (assoc params :received-at (java.util.Date.)))
       {:radar/client-received? true})

     (pco/defresolver client-state-resolver
       "Resolver that returns the last received client state."
       [_ _]
       {:com.wsscode.pathom3.connect.operation/output [:radar/client-state]}
       {:radar/client-state @client-state-atom})

     (defn- flatten-eql-output
       "Flatten nested EQL output to just the top-level attribute keys.
        For root resolvers, returns just the top-level key.
        For entity resolvers, returns all direct output keys."
       [output root?]
       (if root?
         ;; For root resolvers, just get the top-level keys
         (vec (keep #(cond
                       (keyword? %) %
                       (map? %) (first (keys %))
                       :else nil)
                    output))
         ;; For entity/derived resolvers, get all keyword outputs
         (vec (distinct
                (mapcat (fn [item]
                          (cond
                            (keyword? item) [item]
                            (map? item) (keys item)
                            :else []))
                        output)))))

     (defn- extract-resolver-info
       "Extract useful troubleshooting info from a resolver."
       [resolver]
       (try
         (let [config (:config resolver)
               op-name (get config :com.wsscode.pathom3.connect.operation/op-name)
               input (get config :com.wsscode.pathom3.connect.operation/input [])
               output (get config :com.wsscode.pathom3.connect.operation/output [])
               root? (empty? input)
               resolver-type (cond
                               root? :root
                               (and (= 1 (count input))
                                    (some-> (first input) str (str/ends-with? "/id"))) :entity
                               :else :derived)]
           {:name (str op-name)
            :input (vec input)
            :output (flatten-eql-output output root?)
            :type resolver-type})
         (catch Exception _ nil)))

     (defn- extract-mutation-info
       "Extract useful troubleshooting info from a mutation."
       [mutation]
       (try
         (let [config (:config mutation)
               op-name (get config :com.wsscode.pathom3.connect.operation/op-name)
               ;; Try params first, fall back to inferred-params
               params (or (not-empty (get config :com.wsscode.pathom3.connect.operation/params))
                          (get config :com.wsscode.pathom3.connect.operation/inferred-params)
                          [])
               output (get config :com.wsscode.pathom3.connect.operation/output [])]
           {:name (str op-name)
            :params (vec params)
            :output (flatten-eql-output output true)})
         (catch Exception _ nil)))

     (defn- introspect-env
       "Extract resolver, mutation, and capability information from the Pathom environment.
        Returns a map with:
        - :resolvers - grouped by type (:root, :entity, :derived) with inputs/outputs
        - :mutations - list of mutations with params/outputs
        - :capabilities - what middleware/features are active
        - :counts - summary counts"
       [env]
       (try
         (let [index-resolvers (get env :com.wsscode.pathom3.connect.indexes/index-resolvers {})
               index-mutations (get env :com.wsscode.pathom3.connect.indexes/index-mutations {})
               all-resolvers (vals index-resolvers)
               all-mutations (vals index-mutations)
               resolver-infos (->> all-resolvers
                                   (keep extract-resolver-info)
                                   (sort-by :name))
               mutation-infos (->> all-mutations
                                   (keep extract-mutation-info)
                                   (sort-by :name)
                                   vec)
               by-type (group-by :type resolver-infos)
               ;; Remove :type from individual entries since they're grouped
               clean-resolver (fn [r] (dissoc r :type))]
           {:resolvers
            {:root (vec (map clean-resolver (:root by-type)))
             :entity (vec (map clean-resolver (:entity by-type)))
             :derived (vec (map clean-resolver (:derived by-type)))}
            :mutations mutation-infos
            :capabilities
            {:parser (boolean (:parser env))
             :config (boolean (:config env))
             :datomic (boolean (get env :com.fulcrologic.rad.database-adapters.datomic/connections))
             :blob-stores (boolean (get env :com.fulcrologic.rad.blob/permanent-stores))}
            :counts
            {:resolvers (count all-resolvers)
             :root (count (:root by-type))
             :entity (count (:entity by-type))
             :derived (count (:derived by-type))
             :mutations (count all-mutations)
             :attributes (count (keys (get env :com.fulcrologic.rad.attributes/key->attribute)))}})
         (catch Exception e
           {:error (str "Error introspecting env: " (.getMessage e))})))

     (pco/defresolver pathom-env-resolver
       "Resolver that returns Pathom environment info for troubleshooting.
        Returns resolver details (inputs/outputs) grouped by type, plus capability flags.
        Useful for debugging resolution issues - shows how attributes can be resolved."
       [env _]
       {:com.wsscode.pathom3.connect.operation/output [:radar/pathom-env]}
       {:radar/pathom-env (introspect-env env)})

     (def resolvers
       "Vector of all RADAR resolvers to include in your Pathom processor."
       [diagnostic-resolver client-state-resolver submit-client-diagnostic pathom-env-resolver])

     (defn wrap-env
       "Middleware to add RADAR configuration to the pathom environment.

        Usage:
        ```clojure
        (radar/wrap-env handler {:ui-ns 'myapp.ui.root})
        ```

        Options:
        - :ui-ns - Symbol of UI namespace to scan for forms/reports
        - :config-extractor - Optional fn to extract config info from env"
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
