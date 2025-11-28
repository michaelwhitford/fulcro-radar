(ns us.whitford.fulcro-radar.api-test
  (:require
   [clojure.test :refer [deftest testing is]]
   [clojure.string :as str]
   [us.whitford.fulcro-radar.api :as radar]
   [com.fulcrologic.rad.attributes :as attr]))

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
    (let [overview {:rad.diagnostic/mount {:running 3 :states ["a" "b" "c"]}
                    :rad.diagnostic/entities [{:name "user" :fields 5 :id-key :user/id :id-type :uuid}]
                    :rad.diagnostic/entity-counts {"user" 10}
                    :rad.diagnostic/references [{:from :order/user :to :user/id :cardinality :one}]
                    :rad.diagnostic/enums [{:attr :user/role :values #{:admin :user} :cardinality :one}]
                    :rad.diagnostic/constraints {:required [:user/name :user/email]}
                    :rad.diagnostic/forms []
                    :rad.diagnostic/reports []
                    :rad.diagnostic/issues []}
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
    (let [overview {:rad.diagnostic/mount {:running 0 :states []}
                    :rad.diagnostic/entities []
                    :rad.diagnostic/references []
                    :rad.diagnostic/enums []
                    :rad.diagnostic/constraints {}
                    :rad.diagnostic/forms []
                    :rad.diagnostic/reports []
                    :rad.diagnostic/issues []}
          output (radar/format-overview overview)]
      (is (string? output))
      (is (str/includes? output "RAD Diagnostic"))
      (is (str/includes? output "Mount: 0 running"))
      ;; Empty sections should not appear
      (is (not (str/includes? output "Relationships")))
      (is (not (str/includes? output "Enums"))))))

(deftest format-overview-with-config-test
  (testing "format-overview includes configuration section"
    (let [overview {:rad.diagnostic/mount {:running 1 :states ["#'app/config"]}
                    :rad.diagnostic/config {:http-port 3000
                                            :database-paths {:main "/tmp/db"}
                                            :csrf-enabled? true}
                    :rad.diagnostic/entities []
                    :rad.diagnostic/references []
                    :rad.diagnostic/enums []
                    :rad.diagnostic/constraints {}
                    :rad.diagnostic/forms []
                    :rad.diagnostic/reports []
                    :rad.diagnostic/issues []}
          output (radar/format-overview overview)]
      (is (str/includes? output "Configuration"))
      (is (str/includes? output "HTTP port: 3000"))
      (is (str/includes? output "CSRF protection: enabled")))))

(deftest format-overview-with-database-test
  (testing "format-overview includes database info"
    (let [overview {:rad.diagnostic/mount {:running 1 :states []}
                    :rad.diagnostic/database {:main {:datoms 1000 :schema-attrs 50}}
                    :rad.diagnostic/entities []
                    :rad.diagnostic/references []
                    :rad.diagnostic/enums []
                    :rad.diagnostic/constraints {}
                    :rad.diagnostic/forms []
                    :rad.diagnostic/reports []
                    :rad.diagnostic/issues []}
          output (radar/format-overview overview)]
      (is (str/includes? output "Database"))
      (is (str/includes? output ":main")))))

(deftest format-overview-with-issues-test
  (testing "format-overview shows issues section when present"
    (let [overview {:rad.diagnostic/mount {:running 1 :states []}
                    :rad.diagnostic/entities []
                    :rad.diagnostic/references []
                    :rad.diagnostic/enums []
                    :rad.diagnostic/constraints {}
                    :rad.diagnostic/forms []
                    :rad.diagnostic/reports []
                    :rad.diagnostic/issues [":order/user - ref missing target"
                                            ":product/category - missing identities"]}
          output (radar/format-overview overview)]
      (is (str/includes? output "Issues"))
      (is (str/includes? output "ref missing target"))
      (is (str/includes? output "missing identities")))))

(deftest format-overview-with-forms-test
  (testing "format-overview displays form information"
    (let [overview {:rad.diagnostic/mount {:running 1 :states []}
                    :rad.diagnostic/entities []
                    :rad.diagnostic/references []
                    :rad.diagnostic/enums []
                    :rad.diagnostic/constraints {}
                    :rad.diagnostic/forms [{:type :form
                                            :name "app.ui/UserForm"
                                            :title "Edit User"
                                            :route "user"
                                            :id-key :user/id
                                            :attributes [:user/name :user/email]}]
                    :rad.diagnostic/reports []
                    :rad.diagnostic/issues []}
          output (radar/format-overview overview)]
      (is (str/includes? output "Forms"))
      (is (str/includes? output "UserForm"))
      (is (str/includes? output "Edit User")))))

(deftest format-overview-with-reports-test
  (testing "format-overview displays report information"
    (let [overview {:rad.diagnostic/mount {:running 1 :states []}
                    :rad.diagnostic/entities []
                    :rad.diagnostic/references []
                    :rad.diagnostic/enums []
                    :rad.diagnostic/constraints {}
                    :rad.diagnostic/forms []
                    :rad.diagnostic/reports [{:type :report
                                              :name "app.ui/UserList"
                                              :title "All Users"
                                              :route "users"
                                              :source :user/all
                                              :row-pk :user/id
                                              :columns [:user/name :user/email]}]
                    :rad.diagnostic/issues []}
          output (radar/format-overview overview)]
      (is (str/includes? output "Reports"))
      (is (str/includes? output "UserList"))
      (is (str/includes? output "All Users")))))

(deftest format-overview-with-client-state-test
  (testing "format-overview displays client state when present"
    (let [overview {:rad.diagnostic/mount {:running 1 :states []}
                    :rad.diagnostic/entities []
                    :rad.diagnostic/references []
                    :rad.diagnostic/enums []
                    :rad.diagnostic/constraints {}
                    :rad.diagnostic/forms []
                    :rad.diagnostic/reports []
                    :rad.diagnostic/issues []
                    :rad.diagnostic/client-state {:received-at "2024-01-01"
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
    (is (= 3 (count radar/resolvers)))))

(deftest config-keys-test
  (testing "config keys are defined"
    (is (= ::radar/config radar/config-key))
    (is (= ::radar/connections radar/connections-key))
    (is (= ::radar/databases radar/databases-key))))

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
      (is (contains? overview :rad.diagnostic/mount))
      (is (contains? overview :rad.diagnostic/entities))
      (is (contains? overview :rad.diagnostic/summary))
      (is (string? (:rad.diagnostic/summary overview))))))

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
      (is (= 2 (count (:rad.diagnostic/entities overview))))
      (let [user-entity (first (filter #(= "user" (:name %)) (:rad.diagnostic/entities overview)))]
        (is (= 4 (:fields user-entity)))
        (is (= :user/id (:id-key user-entity)))
        (is (= :uuid (:id-type user-entity))))
      ;; Check references
      (is (= 1 (count (:rad.diagnostic/references overview))))
      (let [ref (first (:rad.diagnostic/references overview))]
        (is (= :order/user (:from ref)))
        (is (= :user/id (:to ref))))
      ;; Check enums
      (is (= 1 (count (:rad.diagnostic/enums overview))))
      (let [enum (first (:rad.diagnostic/enums overview))]
        (is (= :user/role (:attr enum)))
        (is (= #{:admin :user :guest} (:values enum))))
      ;; Check constraints
      (is (= 2 (count (get-in overview [:rad.diagnostic/constraints :required]))))
      ;; Check summary
      (is (string? (:rad.diagnostic/summary overview)))
      (is (str/includes? (:rad.diagnostic/summary overview) "6 attrs"))
      (is (str/includes? (:rad.diagnostic/summary overview) "2 entities")))))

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
          issues (:rad.diagnostic/issues overview)]
      (is (seq issues))
      (is (some #(str/includes? % "ref missing target") issues))
      (is (some #(str/includes? % "missing identities") issues)))))

;; =============================================================================
;; Custom db-info-fn and entity-count-fn Tests
;; =============================================================================

(deftest build-overview-with-custom-db-info-fn-test
  (testing "build-overview uses custom db-info-fn"
    (let [custom-db-info (fn [env]
                           {:main {:datoms 5000 :tables 10}
                            :audit {:datoms 1000 :tables 2}})
          env {::radar/config {:ui-ns 'nonexistent.ns
                               :db-info-fn custom-db-info}
               ::attr/key->attribute {}}
          overview (radar/build-overview env)]
      (is (= {:main {:datoms 5000 :tables 10}
              :audit {:datoms 1000 :tables 2}}
             (:rad.diagnostic/database overview))))))

(deftest build-overview-with-custom-entity-count-fn-test
  (testing "build-overview uses custom entity-count-fn"
    (let [custom-entity-count (fn [env attrs-info]
                                {"user" 100
                                 "order" 500})
          user-id-attr {::attr/qualified-key :user/id
                        ::attr/type :uuid
                        ::attr/identity? true}
          order-id-attr {::attr/qualified-key :order/id
                         ::attr/type :uuid
                         ::attr/identity? true}
          env {::radar/config {:ui-ns 'nonexistent.ns
                               :entity-count-fn custom-entity-count}
               ::attr/key->attribute {:user/id user-id-attr
                                      :order/id order-id-attr}}
          overview (radar/build-overview env)]
      (is (= {"user" 100 "order" 500}
             (:rad.diagnostic/entity-counts overview))))))

(deftest build-overview-with-custom-constraint-extractors-test
  (testing "build-overview uses custom constraint extractors"
    (let [;; Custom extractor for indexed attributes
          indexed-extractor (fn [attr]
                              (when (:indexed? attr)
                                {:attr (::attr/qualified-key attr)
                                 :index-type :btree}))
          user-id-attr {::attr/qualified-key :user/id
                        ::attr/type :uuid
                        ::attr/identity? true}
          user-email-attr {::attr/qualified-key :user/email
                           ::attr/type :string
                           :indexed? true  ;; Custom field
                           ::attr/identities #{:user/id}}
          env {::radar/config {:ui-ns 'nonexistent.ns
                               :constraint-extractors {:indexed indexed-extractor}}
               ::attr/key->attribute {:user/id user-id-attr
                                      :user/email user-email-attr}}
          overview (radar/build-overview env)
          indexed-constraints (get-in overview [:rad.diagnostic/constraints :indexed])]
      (is (seq indexed-constraints))
      (is (= :user/email (:attr (first indexed-constraints)))))))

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
