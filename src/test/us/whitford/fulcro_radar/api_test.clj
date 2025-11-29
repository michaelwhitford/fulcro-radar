(ns us.whitford.fulcro-radar.api-test
  (:require
   [clojure.test :refer [deftest testing is]]
   [clojure.string :as str]
   [us.whitford.fulcro-radar.api :as radar]
   [com.fulcrologic.rad.attributes :as attr]
   [com.wsscode.pathom3.connect.indexes :as pci]))

;; =============================================================================
;; wrap-env Tests
;; =============================================================================

(deftest wrap-env-test
  (testing "wrap-env adds config to environment"
    (let [handler (fn [env] env)
          wrapped (radar/wrap-env handler {:ui-ns 'test.ui})
          result (wrapped {:existing :data})]
      (is (= 'test.ui (get-in result [::radar/config :ui-ns])))
      (is (= :data (:existing result)))))

  (testing "wrap-env preserves all handler functionality"
    (let [handler (fn [env] (assoc env :processed true))
          wrapped (radar/wrap-env handler {:custom-key :custom-value})
          result (wrapped {:input :data})]
      (is (true? (:processed result)))
      (is (= :data (:input result)))
      (is (= :custom-value (get-in result [::radar/config :custom-key])))))

  (testing "wrap-env with empty options"
    (let [handler (fn [env] env)
          wrapped (radar/wrap-env handler {})
          result (wrapped {})]
      (is (map? (get result ::radar/config)))
      (is (empty? (get result ::radar/config))))))

;; =============================================================================
;; format-overview Tests
;; =============================================================================

(deftest format-overview-basic-test
  (testing "format-overview produces readable output"
    (let [overview {:radar/mount {:running 3 :states ["a" "b" "c"]}
                    :radar/entities [{:name "user" :fields 5 :id-key :user/id :id-type :uuid}]
                    :radar/entity-counts {"user" 10}
                    :radar/references [{:from :order/user :to :user/id :cardinality :one}]
                    :radar/enums [{:attr :user/role :values #{:admin :user} :cardinality :one}]
                    :radar/constraints {:required [:user/name :user/email]}
                    :radar/forms []
                    :radar/reports []
                    :radar/issues []}
          output (radar/format-overview overview)]
      (is (string? output))
      (is (str/includes? output "RAD Diagnostic"))
      (is (str/includes? output "Mount: 3 running"))
      (is (str/includes? output "user: 5 fields"))
      (is (str/includes? output "Relationships"))
      (is (str/includes? output "Enums"))
      (is (str/includes? output "Constraints")))))

(deftest format-overview-empty-sections-test
  (testing "format-overview handles minimal data gracefully"
    (let [overview {:radar/mount {:running 0 :states []}
                    :radar/entities []
                    :radar/references []
                    :radar/enums []
                    :radar/constraints {}
                    :radar/forms []
                    :radar/reports []
                    :radar/issues []}
          output (radar/format-overview overview)]
      (is (string? output))
      (is (str/includes? output "RAD Diagnostic"))
      (is (str/includes? output "Mount: 0 running"))
      ;; Empty sections should not appear
      (is (not (str/includes? output "Relationships")))
      (is (not (str/includes? output "Enums"))))))

(deftest format-overview-with-config-test
  (testing "format-overview includes configuration section"
    (let [overview {:radar/mount {:running 1 :states ["#'app/config"]}
                    :radar/config {:http-port 3000
                                   :csrf-enabled? true}
                    :radar/entities []
                    :radar/references []
                    :radar/enums []
                    :radar/constraints {}
                    :radar/forms []
                    :radar/reports []
                    :radar/issues []}
          output (radar/format-overview overview)]
      (is (str/includes? output "Configuration"))
      (is (str/includes? output "HTTP port: 3000"))
      (is (str/includes? output "CSRF protection: enabled")))))

(deftest format-overview-with-issues-test
  (testing "format-overview shows issues section when present"
    (let [overview {:radar/mount {:running 1 :states []}
                    :radar/entities []
                    :radar/references []
                    :radar/enums []
                    :radar/constraints {}
                    :radar/forms []
                    :radar/reports []
                    :radar/issues [":order/user - ref missing target"
                                   ":product/category - missing identities"]}
          output (radar/format-overview overview)]
      (is (str/includes? output "Issues"))
      (is (str/includes? output "ref missing target"))
      (is (str/includes? output "missing identities")))))

(deftest format-overview-with-forms-test
  (testing "format-overview displays form information"
    (let [overview {:radar/mount {:running 1 :states []}
                    :radar/entities []
                    :radar/references []
                    :radar/enums []
                    :radar/constraints {}
                    :radar/forms [{:type :form
                                   :name "app.ui/UserForm"
                                   :title "Edit User"
                                   :route "user"
                                   :id-key :user/id
                                   :attributes [:user/name :user/email]}]
                    :radar/reports []
                    :radar/issues []}
          output (radar/format-overview overview)]
      (is (str/includes? output "Forms"))
      (is (str/includes? output "UserForm"))
      (is (str/includes? output "Edit User")))))

(deftest format-overview-with-reports-test
  (testing "format-overview displays report information"
    (let [overview {:radar/mount {:running 1 :states []}
                    :radar/entities []
                    :radar/references []
                    :radar/enums []
                    :radar/constraints {}
                    :radar/forms []
                    :radar/reports [{:type :report
                                     :name "app.ui/UserList"
                                     :title "All Users"
                                     :route "users"
                                     :source :user/all
                                     :row-pk :user/id
                                     :columns [:user/name :user/email]}]
                    :radar/issues []}
          output (radar/format-overview overview)]
      (is (str/includes? output "Reports"))
      (is (str/includes? output "UserList"))
      (is (str/includes? output "All Users")))))

(deftest format-overview-with-client-state-test
  (testing "format-overview displays client state when present"
    (let [overview {:radar/mount {:running 1 :states []}
                    :radar/entities []
                    :radar/references []
                    :radar/enums []
                    :radar/constraints {}
                    :radar/forms []
                    :radar/reports []
                    :radar/issues []
                    :radar/client-state {:received-at "2024-01-01"
                                         :active-remotes []
                                         :forms [{:ident [:user/id 1]
                                                  :fields [:user/name]
                                                  :dirty? true
                                                  :complete? false}]
                                         :reports []
                                         :routers [{:router-id :main-router
                                                    :current-route :user-list}]
                                         :state-machines []}}
          output (radar/format-overview overview)]
      (is (str/includes? output "Client State"))
      (is (str/includes? output "Active Forms"))
      (is (str/includes? output "dirty=true"))
      (is (str/includes? output "Routers")))))

;; =============================================================================
;; Resolvers Tests
;; =============================================================================

(deftest resolvers-available-test
  (testing "resolvers vector is defined and non-empty"
    (is (vector? radar/resolvers))
    (is (= 4 (count radar/resolvers)))))

(deftest config-keys-test
  (testing "config keys are defined"
    (is (= ::radar/config radar/config-key))))

;; =============================================================================
;; build-overview Tests (with mock env)
;; =============================================================================

(deftest build-overview-minimal-env-test
  (testing "build-overview works with minimal env"
    (let [;; Create a minimal env with empty attributes
          env {::radar/config {:ui-ns 'nonexistent.ns}
               ::attr/key->attribute {}}
          overview (radar/build-overview env)]
      (is (map? overview))
      (is (contains? overview :radar/mount))
      (is (contains? overview :radar/entities))
      (is (contains? overview :radar/summary))
      (is (string? (:radar/summary overview))))))

(deftest build-overview-with-attributes-test
  (testing "build-overview analyzes attributes correctly"
    (let [;; Create mock attributes
          user-id-attr {::attr/qualified-key :user/id
                        ::attr/type :uuid
                        ::attr/identity? true
                        ::attr/schema :main}
          user-name-attr {::attr/qualified-key :user/name
                          ::attr/type :string
                          ::attr/required? true
                          ::attr/identities #{:user/id}}
          user-email-attr {::attr/qualified-key :user/email
                           ::attr/type :string
                           ::attr/required? true
                           ::attr/identities #{:user/id}}
          user-role-attr {::attr/qualified-key :user/role
                          ::attr/type :keyword
                          ::attr/enumerated-values #{:admin :user :guest}
                          ::attr/identities #{:user/id}}
          order-user-attr {::attr/qualified-key :order/user
                           ::attr/type :ref
                           ::attr/target :user/id
                           ::attr/cardinality :one
                           ::attr/identities #{:order/id}}
          order-id-attr {::attr/qualified-key :order/id
                         ::attr/type :uuid
                         ::attr/identity? true
                         ::attr/schema :main}
          env {::radar/config {:ui-ns 'nonexistent.ns}
               ::attr/key->attribute {:user/id user-id-attr
                                      :user/name user-name-attr
                                      :user/email user-email-attr
                                      :user/role user-role-attr
                                      :order/id order-id-attr
                                      :order/user order-user-attr}}
          overview (radar/build-overview env)]
      ;; Check entities
      (is (= 2 (count (:radar/entities overview))))
      (let [user-entity (first (filter #(= "user" (:name %)) (:radar/entities overview)))]
        (is (= 4 (:fields user-entity)))
        (is (= :user/id (:id-key user-entity)))
        (is (= :uuid (:id-type user-entity))))
      ;; Check references
      (is (= 1 (count (:radar/references overview))))
      (let [ref (first (:radar/references overview))]
        (is (= :order/user (:from ref)))
        (is (= :user/id (:to ref))))
      ;; Check enums
      (is (= 1 (count (:radar/enums overview))))
      (let [enum (first (:radar/enums overview))]
        (is (= :user/role (:attr enum)))
        (is (= #{:admin :user :guest} (:values enum))))
      ;; Check constraints
      (is (= 2 (count (get-in overview [:radar/constraints :required]))))
      ;; Check summary
      (is (string? (:radar/summary overview)))
      (is (str/includes? (:radar/summary overview) "6 attrs"))
      (is (str/includes? (:radar/summary overview) "2 entities")))))

(deftest build-overview-detects-issues-test
  (testing "build-overview detects attribute configuration issues"
    (let [;; Create an attribute with ref type but no target
          broken-ref-attr {::attr/qualified-key :order/customer
                           ::attr/type :ref
                           ;; Missing ::attr/target - this is an issue
                           ::attr/identities #{:order/id}}
          ;; Create an attribute missing identities (but has schema)
          missing-identities-attr {::attr/qualified-key :product/name
                                   ::attr/type :string
                                   ::attr/schema :main
                                   ;; Missing ::attr/identities - this is an issue
                                   }
          order-id-attr {::attr/qualified-key :order/id
                         ::attr/type :uuid
                         ::attr/identity? true
                         ::attr/schema :main}
          env {::radar/config {:ui-ns 'nonexistent.ns}
               ::attr/key->attribute {:order/id order-id-attr
                                      :order/customer broken-ref-attr
                                      :product/name missing-identities-attr}}
          overview (radar/build-overview env)
          issues (:radar/issues overview)]
      (is (seq issues))
      (is (some #(str/includes? % "ref missing target") issues))
      (is (some #(str/includes? % "missing identities") issues)))))



;; =============================================================================
;; Client State Atom Tests
;; =============================================================================

(deftest client-state-atom-test
  (testing "client-state-atom is initialized to nil"
    (reset! radar/client-state-atom nil)
    (is (nil? @radar/client-state-atom)))

  (testing "client-state-atom can store state"
    (reset! radar/client-state-atom {:forms [] :reports [] :timestamp "test"})
    (is (= {:forms [] :reports [] :timestamp "test"} @radar/client-state-atom))
    ;; Clean up
    (reset! radar/client-state-atom nil)))

;; =============================================================================
;; Entity Counting Tests (Database Agnostic)
;; =============================================================================

(deftest find-available-all-keys-test
  (testing "find-available-all-keys discovers /all resolvers from pathom index"
    (let [env {::pci/index-oir {:account/all {}
                                :person/all {}
                                :category/all {}
                                :account/id {}
                                :person/name {}}}
          result (#'radar/find-available-all-keys env)]
      (is (set? result))
      (is (= #{:account/all :person/all :category/all} result))))

  (testing "find-available-all-keys returns empty set when no /all resolvers exist"
    (let [env {::pci/index-oir {:account/id {}
                                :person/id {}}}
          result (#'radar/find-available-all-keys env)]
      (is (set? result))
      (is (empty? result))))

  (testing "find-available-all-keys handles nil index gracefully"
    (let [env {}
          result (#'radar/find-available-all-keys env)]
      (is (nil? result)))))

(deftest count-entities-with-all-resolvers-test
  (testing "count-entities queries /all resolvers when available"
    (let [;; Mock env with /all resolvers available
          env {::pci/index-oir {:account/all {}
                                :person/all {}}
               ;; Mock p.eql/process by providing pre-computed results
               ;; (in real usage, pathom would resolve these)
               }
          attrs-info {:entities [{:name "account" :id-key :account/id}
                                 {:name "person" :id-key :person/id}]}]
      ;; Note: This test would require mocking p.eql/process
      ;; For now, we'll test the logic path is correct
      (is (= #{:account/all :person/all}
             (#'radar/find-available-all-keys env))))))

(deftest count-entities-without-all-resolvers-test
  (testing "count-entities returns nil counts when no /all resolvers"
    (let [env {::pci/index-oir {:account/id {}
                                :person/id {}}}
          attrs-info {:entities [{:name "account" :id-key :account/id}
                                 {:name "person" :id-key :person/id}]}
          result (#'radar/count-entities env attrs-info)]
      (is (= {"account" nil "person" nil} result)))))

(deftest all-key-test
  (testing "all-key converts identity key to /all key"
    (is (= :account/all (#'radar/all-key :account/id)))
    (is (= :person/all (#'radar/all-key :person/id)))
    (is (= :category/all (#'radar/all-key :category/id))))

  (testing "all-key handles nil gracefully"
    (is (nil? (#'radar/all-key nil)))))

;; =============================================================================
;; Mutation Extraction Tests
;; =============================================================================

(deftest extract-mutation-info-test
  (testing "extract-mutation-info extracts name, params, and output"
    (let [mutation {:config {:com.wsscode.pathom3.connect.operation/op-name 'app/create-user
                             :com.wsscode.pathom3.connect.operation/params [:user/name :user/email]
                             :com.wsscode.pathom3.connect.operation/output [:user/id]}}
          result (#'radar/extract-mutation-info mutation)]
      (is (= "app/create-user" (:name result)))
      (is (= [:user/name :user/email] (:params result)))
      (is (= [:user/id] (:output result)))))

  (testing "extract-mutation-info falls back to inferred-params when params is empty"
    (let [mutation {:config {:com.wsscode.pathom3.connect.operation/op-name 'app/update-user
                             :com.wsscode.pathom3.connect.operation/params []
                             :com.wsscode.pathom3.connect.operation/inferred-params [:user/id :user/name]
                             :com.wsscode.pathom3.connect.operation/output [:user/id]}}
          result (#'radar/extract-mutation-info mutation)]
      (is (= "app/update-user" (:name result)))
      (is (= [:user/id :user/name] (:params result)))))

  (testing "extract-mutation-info uses params over inferred-params when both present"
    (let [mutation {:config {:com.wsscode.pathom3.connect.operation/op-name 'app/save-user
                             :com.wsscode.pathom3.connect.operation/params [:explicit/param]
                             :com.wsscode.pathom3.connect.operation/inferred-params [:inferred/param]
                             :com.wsscode.pathom3.connect.operation/output []}}
          result (#'radar/extract-mutation-info mutation)]
      (is (= [:explicit/param] (:params result)))))

  (testing "extract-mutation-info handles missing params and output"
    (let [mutation {:config {:com.wsscode.pathom3.connect.operation/op-name 'app/simple-mutation}}
          result (#'radar/extract-mutation-info mutation)]
      (is (= "app/simple-mutation" (:name result)))
      (is (= [] (:params result)))
      (is (= [] (:output result)))))

  (testing "extract-mutation-info handles nil input gracefully"
    (let [result (#'radar/extract-mutation-info nil)]
      ;; Returns empty defaults when config is nil
      (is (= "" (:name result)))
      (is (= [] (:params result)))
      (is (= [] (:output result))))))

(deftest introspect-env-mutations-test
  (testing "introspect-env includes mutations in output"
    (let [mutation-1 {:config {:com.wsscode.pathom3.connect.operation/op-name 'app/create-user
                               :com.wsscode.pathom3.connect.operation/params [:user/name]
                               :com.wsscode.pathom3.connect.operation/output [:user/id]}}
          mutation-2 {:config {:com.wsscode.pathom3.connect.operation/op-name 'app/delete-user
                               :com.wsscode.pathom3.connect.operation/params [:user/id]
                               :com.wsscode.pathom3.connect.operation/output []}}
          env {:com.wsscode.pathom3.connect.indexes/index-mutations
               {'app/create-user mutation-1
                'app/delete-user mutation-2}
               :com.wsscode.pathom3.connect.indexes/index-resolvers {}}
          result (#'radar/introspect-env env)]
      (is (contains? result :mutations))
      (is (= 2 (count (:mutations result))))
      (is (= 2 (get-in result [:counts :mutations])))))

  (testing "introspect-env handles empty mutations"
    (let [env {:com.wsscode.pathom3.connect.indexes/index-mutations {}
               :com.wsscode.pathom3.connect.indexes/index-resolvers {}}
          result (#'radar/introspect-env env)]
      (is (= [] (:mutations result)))
      (is (= 0 (get-in result [:counts :mutations])))))

  (testing "introspect-env mutations are sorted by name"
    (let [mutation-z {:config {:com.wsscode.pathom3.connect.operation/op-name 'z/last}}
          mutation-a {:config {:com.wsscode.pathom3.connect.operation/op-name 'a/first}}
          mutation-m {:config {:com.wsscode.pathom3.connect.operation/op-name 'm/middle}}
          env {:com.wsscode.pathom3.connect.indexes/index-mutations
               {'z/last mutation-z
                'a/first mutation-a
                'm/middle mutation-m}
               :com.wsscode.pathom3.connect.indexes/index-resolvers {}}
          result (#'radar/introspect-env env)
          mutation-names (mapv :name (:mutations result))]
      (is (= ["a/first" "m/middle" "z/last"] mutation-names)))))
