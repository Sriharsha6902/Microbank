(() => {
  const REPO_URL = "https://github.com/Sriharsha6902/Microbank";
  const BRANCH = "main";

  const SERVICES = [
    {
      name: "gateway-service",
      folder: "gateway_service",
      category: "Platform / Infra",
      badgeClass: "badge-infra",
      port: "8080",
      db: "auth_db (R2DBC session read)",
      kafka: "Disabled (HTTP edge only)",
      role: "Reactive Spring Cloud Gateway validating JWTs, stripping spoofed headers, signing X-Internal-Auth, echoing X-Correlation-Id, and routing to 7 lb:// backends."
    },
    {
      name: "auth-service",
      folder: "auth_service",
      category: "Platform / Infra",
      badgeClass: "badge-infra",
      port: "8087",
      db: "auth_db",
      kafka: "Disabled",
      role: "Username/password authentication (BCrypt), JWT access tokens, rotating refresh tokens, /auth/logout, and /auth/logout-all session revocation."
    },
    {
      name: "config-service",
      folder: "config_service",
      category: "Platform / Infra",
      badgeClass: "badge-infra",
      port: "8888",
      db: "None (Git-backed config)",
      kafka: "Disabled",
      role: "Spring Cloud Config Server secured with Basic Auth and Consul discovery, supplying centralized configuration to all microservices."
    },
    {
      name: "orchestrator-service",
      folder: "orchestrator_service",
      category: "Core Banking",
      badgeClass: "badge-core",
      port: "8086",
      db: "saga_db",
      kafka: "Produces transaction-events (outbox)",
      role: "Transfer Saga coordinator with persistent saga_instances, idempotency keys, compensation rollback, and Resilience4j circuit breaker + retry."
    },
    {
      name: "account-service",
      folder: "account_service",
      category: "Core Banking",
      badgeClass: "badge-core",
      port: "8081",
      db: "account_db",
      kafka: "Produces account-events (outbox)",
      role: "Account lifecycle (ACTIVE/FROZEN/CLOSED), ownership/RBAC enforcement, optimistic-locked balances, and idempotent balance_operations debit/credit."
    },
    {
      name: "transaction-service",
      folder: "transaction_service",
      category: "Core Banking",
      badgeClass: "badge-core",
      port: "8082",
      db: "transaction_db",
      kafka: "Produces transaction-events (outbox)",
      role: "Idempotent transfers, withdrawals, and deposits using short DB transaction boundaries, paginated account history, and signed account-service REST calls."
    },
    {
      name: "ledger-service",
      folder: "ledger_service",
      category: "Event / Async",
      badgeClass: "badge-event",
      port: "8085",
      db: "ledger_db",
      kafka: "Consumes transaction-events, loan-events; produces ledger-events",
      role: "Immutable double-entry ledger recording DEBIT/CREDIT legs, REVERSED compensations, loan disbursements/repayments, and TOCTOU-safe idempotency."
    },
    {
      name: "loan-analytics-service",
      folder: "loan_service",
      category: "Core Banking",
      badgeClass: "badge-core",
      port: "8084",
      db: "loan_db",
      kafka: "Produces loan-events (outbox)",
      role: "Loan applications, BigDecimal EMI calculations, approval/disbursement (credits account), repayments (debits account, rejects overpayments)."
    },
    {
      name: "fraud-service",
      folder: "fraud_service",
      category: "Event / Async",
      badgeClass: "badge-event",
      port: "8088",
      db: "fraud_db",
      kafka: "Consumes transaction-events; produces fraud-events",
      role: "Online logistic regression scoring over 7 features with SGD feedback (POST /fraud/feedback), PostgreSQL alert persistence, and optional ExternalMlClient webhook."
    },
    {
      name: "notification-service",
      folder: "notification_service",
      category: "Event / Async",
      badgeClass: "badge-event",
      port: "8083",
      db: "notification_db",
      kafka: "Consumes all 5 domain topics",
      role: "Idempotent HTML-escaped email alerts dispatched synchronously before marking notification_events processed so SMTP failures retry and route to *.DLT."
    },
    {
      name: "common-lib",
      folder: "common-lib",
      category: "Shared Lib",
      badgeClass: "badge-shared",
      port: "Library JAR",
      db: "None",
      kafka: "KafkaTopics, Producer/Consumer configs, DLT handler",
      role: "Shared event records, InternalAuthSigner (HMAC-SHA256), SnowFlakeGen, MoneyUtils, CorrelationIdFilter/Interceptor, and OpenTelemetry/Zipkin deps."
    },
    {
      name: "load-test",
      folder: "load-test",
      category: "Testing",
      badgeClass: "badge-shared",
      port: "CLI Runner",
      db: "None",
      kafka: "Polls ledger convergence via Gateway",
      role: "Isolated JDK 21 HttpClient + Virtual Threads open-model generator verifying 5 exact BigDecimal invariants (smoke 50 RPS, target 1,000 RPS)."
    }
  ];

  const ROADMAP_ITEMS = [
    { status: "Completed", phase: "Baseline", area: "Security", title: "Zero-trust HMAC internal auth & spoof stripping", desc: "X-Internal-Auth signing at Gateway, InternalAuthFilter across downstream services, and isolated RBAC/ownership checks." },
    { status: "Completed", phase: "Baseline", area: "Reliability", title: "Transactional Outbox & Kafka 4.0 KRaft + DLT", desc: "outbox_events + OutboxRelay across core write services with ErrorHandlingDeserializer and *.DLT dead-letter recovery." },
    { status: "Completed", phase: "Baseline", area: "Data", title: "Database-per-service PostgreSQL isolation", desc: "8 isolated PostgreSQL databases provisioned via docker/postgres/init-dbs.sql with schema.sql and ddl-auto: validate." },
    { status: "Completed", phase: "Baseline", area: "ML / Fraud", title: "Embedded ML fraud scoring & feedback API", desc: "Online logistic regression (7 features), SGD feedback endpoint, PostgreSQL persistence, and ExternalMlClient webhook adapter." },
    { status: "Completed", phase: "Baseline", area: "Observability", title: "OpenTelemetry / Zipkin distributed tracing", desc: "micrometer-tracing-bridge-otel, Zipkin exporter, Kafka observation, W3C traceparent, X-Correlation-Id MDC logs, and Zipkin container." },
    { status: "Completed", phase: "Baseline", area: "Testing", title: "Isolated 1,000 req/sec virtual-thread load test", desc: "load-test/ module with smoke/target profiles, duplicate Idempotency-Key replays, 5 BigDecimal invariants, and SMOKE_TEST_README.md." },
    { status: "Completed", phase: "Baseline", area: "Platform", title: "Kubernetes Kustomize manifests", desc: "k8s/ manifests with readiness/liveness probes, CPU/memory limits, Postgres PVC, TLS Ingress template, and .env.example." },
    { status: "Planned", phase: "Phase 1", area: "DevEx", title: "GitHub Actions CI/CD pipeline", desc: "Automated per-module Gradle test/build matrix, static checks, and container image publishing (beyond Pages deployment)." },
    { status: "Planned", phase: "Phase 1", area: "Data", title: "Flyway versioned migrations", desc: "Replace schema.sql bootstrap with reversible Flyway migrations across all 8 PostgreSQL databases." },
    { status: "Planned", phase: "Phase 1", area: "Security / Perf", title: "Redis rate limiting & JWT revocation", desc: "Token-bucket Gateway rate limiting, immediate access-token blacklist, and shared fraud velocity store." },
    { status: "Planned", phase: "Phase 1", area: "Reliability", title: "Multi-replica outbox claim locking", desc: "Add FOR UPDATE SKIP LOCKED (or ShedLock) to OutboxRelay so horizontal replicas never double-publish." },
    { status: "Planned", phase: "Phase 1", area: "Ops", title: "Kubernetes tracing parity", desc: "Add Zipkin/Tempo deployment manifest and tracing env vars (ZIPKIN_ENDPOINT, TRACING_SAMPLING_PROBABILITY, KAFKA_OBSERVATION_ENABLED) to k8s/configmap.yaml." },
    { status: "Planned", phase: "Phase 2 (TO-DO)", area: "ML / Fraud", title: "Python ML-based fraud detector sidecar", desc: "Standalone Python service (FastAPI / scikit-learn or ONNX) consuming transaction-events for real-time scoring via FRAUD_EXTERNAL_ML_ENDPOINT." },
    { status: "Planned", phase: "Phase 2", area: "ML / Fraud", title: "Model lifecycle & drift monitoring", desc: "Offline evaluation pipeline, versioned model artifacts, and Prometheus precision/recall/score-drift alerts." },
    { status: "Planned", phase: "Phase 2", area: "Quality", title: "Testcontainers E2E test suite", desc: "Real PostgreSQL + Kafka integration tests covering schema validation, DLT routing, Saga rollback, and outbox recovery." },
    { status: "Planned", phase: "Phase 2", area: "Observability", title: "Grafana dashboards & Alertmanager rules", desc: "Provisioned dashboards for latency, errors, HikariCP saturation, Kafka consumer lag, and fraud spike alerts." },
    { status: "Planned", phase: "Phase 2", area: "DevEx", title: "Aggregated OpenAPI / Swagger UI", desc: "Extend springdoc-openapi beyond ledger-service and orchestrator-service to all API services and aggregate at Gateway." },
    { status: "Planned", phase: "Phase 2", area: "Performance", title: "Live 1,000 req/sec benchmark report", desc: "Execute load-test/ target profile against a tuned Docker/K8s stack and publish measured bottlenecks and tuning results." },
    { status: "Planned", phase: "Phase 3", area: "Core Domain", title: "Multi-currency accounts & FX (ISO 4217)", desc: "FX rate conversion with explicit BigDecimal scale and RoundingMode.HALF_EVEN." },
    { status: "Planned", phase: "Phase 3", area: "Core Domain", title: "Account statements (CSV / PDF)", desc: "Date-range, paginated ledger and transaction statement exports." },
    { status: "Planned", phase: "Phase 3", area: "Core Domain", title: "Beneficiaries & transfer limits", desc: "Saved payees plus per-transaction and daily rolling limits checked before Saga start." },
    { status: "Planned", phase: "Phase 3", area: "Scheduling", title: "Recurring transfers & loan EMI auto-debit", desc: "Distributed scheduled jobs (ShedLock / Quartz) with idempotent execution keys." },
    { status: "Planned", phase: "Phase 3", area: "Architecture", title: "Single transfer write path", desc: "Consolidate transfer initiation through orchestrator-service with transaction-service focused on immutable history/queries." },
    { status: "Planned", phase: "Phase 4", area: "Compliance", title: "Immutable audit-service", desc: "Append-only Kafka consumer capturing actor, action, target, timestamp, and X-Correlation-Id." },
    { status: "Planned", phase: "Phase 4", area: "Security", title: "MFA / OTP step-up authentication", desc: "TOTP or email OTP challenge for high-value or fraud-flagged transfers." },
    { status: "Planned", phase: "Phase 4", area: "API Governance", title: "API versioning (/api/v1)", desc: "Explicit versioned Gateway routes and backward-compatible evolution policy." },
    { status: "Planned", phase: "Phase 4", area: "Streaming", title: "Debezium CDC outbox", desc: "Optional Kafka Connect CDC replacement for polling OutboxRelay at high TPS." },
    { status: "Planned", phase: "Phase 4", area: "Platform", title: "HA Kafka/Postgres, Vault & GitOps", desc: "Multi-broker KRaft Kafka, PostgreSQL failover, External Secrets/Vault, Helm chart, and ArgoCD." },
    { status: "Planned", phase: "Phase 4", area: "UX", title: "Customer web / mobile portal", desc: "Lightweight frontend consuming Gateway APIs for login, transfers, statements, loans, and fraud alerts." }
  ];

  const ARCH_DIAGRAM = `flowchart TD
    Client["Client / Load Test"] --> GW["gateway-service :8080 (JWT + HMAC Sign)"]
    GW --> AUTH["auth-service :8087"]
    GW --> ORCH["orchestrator-service :8086"]
    GW --> ACC["account-service :8081"]
    GW --> TX["transaction-service :8082"]
    GW --> LDG["ledger-service :8085"]
    GW --> LOAN["loan-analytics-service :8084"]
    GW --> FRAUD["fraud-service :8088"]

    ORCH --> ACC
    ORCH --> TX
    TX --> ACC
    LOAN --> ACC

    CONSUL["Consul :8500 (Discovery)"] -.-> GW
    CFG["config-service :8888"] -.-> GW

    AUTH & ACC & TX & ORCH & LDG & LOAN & FRAUD & NOTIF["notification-service :8083"] --> PG[("PostgreSQL 17 (8 Isolated DBs)")]
    ACC & TX & ORCH & LDG & LOAN & FRAUD --> KAFKA["Kafka 4.0 KRaft (5 Topics + .DLT)"]
    KAFKA --> LDG
    KAFKA --> FRAUD
    KAFKA --> NOTIF

    GW & ACC & TX & ORCH & LDG & LOAN & FRAUD & NOTIF --> ZIP["Zipkin :9411 (OpenTelemetry)"]
    PROM["Prometheus :9090"] --> GRAF["Grafana :3000"]
    CONSUL -.-> PROM`;

  function escapeHtml(str) {
    return String(str)
      .replaceAll("&", "&amp;")
      .replaceAll("<", "&lt;")
      .replaceAll(">", "&gt;")
      .replaceAll('"', "&quot;");
  }

  function renderServices() {
    const grid = document.getElementById("serviceGrid");
    const search = (document.getElementById("serviceSearch")?.value || "").trim().toLowerCase();
    const activeCat = document.querySelector("#serviceFilters .chip.active")?.dataset.category || "All";

    const filtered = SERVICES.filter((s) => {
      const catOk = activeCat === "All" || s.category === activeCat;
      const haystack = `${s.name} ${s.folder} ${s.category} ${s.port} ${s.db} ${s.kafka} ${s.role}`.toLowerCase();
      return catOk && (!search || haystack.includes(search));
    });

    if (!filtered.length) {
      grid.innerHTML = `<div class="empty-state">No modules match <strong>${escapeHtml(search)}</strong> in <strong>${escapeHtml(activeCat)}</strong>.</div>`;
      return;
    }

    grid.innerHTML = filtered.map((s) => `
      <article class="card">
        <div class="card-top">
          <h3><code>${escapeHtml(s.name)}</code></h3>
          <span class="badge ${s.badgeClass}">${escapeHtml(s.category)}</span>
        </div>
        <p>${escapeHtml(s.role)}</p>
        <div class="meta-list">
          <div><strong>Port / Type:</strong> ${escapeHtml(s.port)}</div>
          <div><strong>Database:</strong> ${escapeHtml(s.db)}</div>
          <div><strong>Kafka:</strong> ${escapeHtml(s.kafka)}</div>
        </div>
        <a class="card-link" href="${REPO_URL}/tree/${BRANCH}/${s.folder}" target="_blank" rel="noopener noreferrer">View ${escapeHtml(s.folder)}/ on GitHub &rarr;</a>
      </article>
    `).join("");
  }

  function renderRoadmap() {
    const list = document.getElementById("roadmapList");
    const activeStatus = document.querySelector("#roadmapFilters .chip.active")?.dataset.status || "All";
    const filtered = ROADMAP_ITEMS.filter((item) => activeStatus === "All" || item.status === activeStatus);

    list.innerHTML = filtered.map((item) => `
      <div class="roadmap-item">
        <div>
          <h4>${escapeHtml(item.title)}</h4>
          <p>${escapeHtml(item.desc)}</p>
        </div>
        <div class="roadmap-meta">
          <span class="badge ${item.status === "Completed" ? "badge-done" : "badge-planned"}">${escapeHtml(item.status)}</span>
          <span>${escapeHtml(item.phase)} &middot; ${escapeHtml(item.area)}</span>
        </div>
      </div>
    `).join("");
  }

  function setupTabs(containerId) {
    const root = document.getElementById(containerId);
    if (!root) return;
    const buttons = root.querySelectorAll(".tab-btn");
    const panels = root.querySelectorAll(".tab-panel");
    buttons.forEach((btn) => {
      btn.addEventListener("click", () => {
        buttons.forEach((b) => {
          b.classList.remove("active");
          b.setAttribute("aria-selected", "false");
        });
        panels.forEach((p) => p.classList.remove("active"));
        btn.classList.add("active");
        btn.setAttribute("aria-selected", "true");
        const target = root.querySelector(`#${btn.dataset.tab}`);
        if (target) target.classList.add("active");
      });
    });
  }

  function setupCopyButtons() {
    document.querySelectorAll(".copy-btn").forEach((btn) => {
      btn.addEventListener("click", async () => {
        const pre = btn.closest(".code-block")?.querySelector("pre code");
        if (!pre) return;
        const text = pre.innerText;
        try {
          await navigator.clipboard.writeText(text);
          const original = btn.textContent;
          btn.textContent = "Copied!";
          setTimeout(() => { btn.textContent = original; }, 1400);
        } catch {
          const area = document.createElement("textarea");
          area.value = text;
          document.body.appendChild(area);
          area.select();
          document.execCommand("copy");
          area.remove();
          btn.textContent = "Copied!";
          setTimeout(() => { btn.textContent = "Copy"; }, 1400);
        }
      });
    });
  }

  function setupScrollSpy() {
    const navLinks = Array.from(document.querySelectorAll(".nav-links a[href^='#']"));
    const sections = navLinks
      .map((a) => document.querySelector(a.getAttribute("href")))
      .filter(Boolean);

    if (!("IntersectionObserver" in window) || !sections.length) return;
    const observer = new IntersectionObserver((entries) => {
      const visible = entries
        .filter((e) => e.isIntersecting)
        .sort((a, b) => b.intersectionRatio - a.intersectionRatio)[0];
      if (!visible) return;
      navLinks.forEach((a) => {
        a.classList.toggle("active", a.getAttribute("href") === `#${visible.target.id}`);
      });
    }, { rootMargin: "-25% 0px -60% 0px", threshold: [0.1, 0.4, 0.7] });

    sections.forEach((sec) => observer.observe(sec));
  }

  async function renderMermaid() {
    const el = document.getElementById("archDiagram");
    if (!el) return;
    const theme = document.documentElement.getAttribute("data-theme") === "light" ? "default" : "dark";
    if (!window.mermaid) {
      el.innerHTML = `<pre class="mermaid-fallback">${escapeHtml(ARCH_DIAGRAM)}\n\n(Diagram renderer CDN unavailable offline — displaying Mermaid source.)</pre>`;
      return;
    }
    try {
      window.mermaid.initialize({
        startOnLoad: false,
        theme,
        securityLevel: "strict",
        flowchart: { htmlLabels: false, curve: "basis" }
      });
      const id = `mb-arch-${Date.now()}`;
      const { svg } = await window.mermaid.render(id, ARCH_DIAGRAM);
      el.innerHTML = svg;
    } catch {
      el.innerHTML = `<pre class="mermaid-fallback">${escapeHtml(ARCH_DIAGRAM)}</pre>`;
    }
  }

  function applyTheme(theme) {
    document.documentElement.setAttribute("data-theme", theme);
    localStorage.setItem("microbank-theme", theme);
    const toggle = document.getElementById("themeToggle");
    if (toggle) {
      toggle.textContent = theme === "light" ? "Dark mode" : "Light mode";
      toggle.setAttribute("aria-label", theme === "light" ? "Switch to dark mode" : "Switch to light mode");
    }
    renderMermaid();
  }

  function init() {
    const saved = localStorage.getItem("microbank-theme");
    const initial = saved === "light" ? "light" : "dark";
    applyTheme(initial);

    document.getElementById("themeToggle")?.addEventListener("click", () => {
      const current = document.documentElement.getAttribute("data-theme");
      applyTheme(current === "light" ? "dark" : "light");
    });

    const menuToggle = document.getElementById("menuToggle");
    const navLinks = document.getElementById("navLinks");
    menuToggle?.addEventListener("click", () => {
      const open = navLinks?.classList.toggle("open");
      menuToggle.setAttribute("aria-expanded", String(Boolean(open)));
    });
    navLinks?.querySelectorAll("a").forEach((a) => {
      a.addEventListener("click", () => {
        navLinks.classList.remove("open");
        menuToggle?.setAttribute("aria-expanded", "false");
      });
    });

    document.getElementById("serviceSearch")?.addEventListener("input", renderServices);
    document.querySelectorAll("#serviceFilters .chip").forEach((chip) => {
      chip.addEventListener("click", () => {
        document.querySelectorAll("#serviceFilters .chip").forEach((c) => c.classList.remove("active"));
        chip.classList.add("active");
        renderServices();
      });
    });

    document.querySelectorAll("#roadmapFilters .chip").forEach((chip) => {
      chip.addEventListener("click", () => {
        document.querySelectorAll("#roadmapFilters .chip").forEach((c) => c.classList.remove("active"));
        chip.classList.add("active");
        renderRoadmap();
      });
    });

    renderServices();
    renderRoadmap();
    setupTabs("pipelineTabs");
    setupTabs("quickstartTabs");
    setupCopyButtons();
    setupScrollSpy();

    window.addEventListener("microbank:mermaid-ready", renderMermaid, { once: true });
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})();
