# Online Food Ordering System — Kubernetes Deployment & Monitoring (SSED AI316B — Set B)

**Student:** Jayant Singh  
**University Roll No:** 202401100400102  
**Forked Repository:** `https://github.com/jayant817/SSED-ESE-Set-B`

---

## Architecture Overview

- **Frontend (`frontend/`)**: Angular 18 standalone application served by Nginx (`nginx:1.27-alpine`), reverse-proxying `/api/` and `/actuator/` to `http://backend:8080`.
- **Backend (`backend/`)**: Java 17 / Spring Boot 3.3.5 REST API exposing `/api/menu`, `/api/orders`, `/health`, `/api/health`, and `/actuator/prometheus` (Micrometer + Prometheus histogram buckets enabled). Connects to MySQL via Kubernetes Service DNS (`mysql.food-ordering.svc.cluster.local:3306`) and persists demo orders in the `demo_orders` table.
- **Database (`mysql:8.0`)**: Deployed in the `food-ordering` Namespace with a `1Gi` `ReadWriteOnce` PersistentVolumeClaim (`mysql-pvc`) and Kubernetes Secret credentials.
- **Monitoring (`k8s/monitoring/`, `prometheus/`, `monitoring/`)**: Prometheus (`v2.55.1`), `kube-state-metrics` (`v2.13.0`), and Grafana (`v11.3.0`) deployed in the `monitoring` Namespace with provisioned Prometheus datasource, **Food Ordering Application Performance** dashboard, and a P95 > 1s latency alert rule.

---

## Q1 — Containerization & Kubernetes Deployment

### Part A — Docker Containerization

Multi-stage Dockerfiles separate build toolchains from lightweight runtime images:

- **Backend (`backend/Dockerfile`)**: Builds the JAR using `maven:3.9-eclipse-temurin-17` and runs as a non-root user on `eclipse-temurin:17-jre-alpine`.
- **Frontend (`frontend/Dockerfile`)**: Compiles the production Angular bundle using `node:20-alpine` and serves static assets via `nginx:1.27-alpine`.

#### Container Images (Docker Hub)

- Backend: `jayantsingh89/food-ordering-backend:1.0.0` (and `:latest`) — `https://hub.docker.com/r/jayantsingh89/food-ordering-backend`
- Frontend: `jayantsingh89/food-ordering-frontend:1.0.0` (and `:latest`) — `https://hub.docker.com/r/jayantsingh89/food-ordering-frontend`

```bash
# Build images
docker build -t jayantsingh89/food-ordering-backend:1.0.0 -t jayantsingh89/food-ordering-backend:latest ./backend
docker build -t jayantsingh89/food-ordering-frontend:1.0.0 -t jayantsingh89/food-ordering-frontend:latest ./frontend

# Push images to Docker Hub
docker login -u jayantsingh89
docker push jayantsingh89/food-ordering-backend:1.0.0
docker push jayantsingh89/food-ordering-backend:latest
docker push jayantsingh89/food-ordering-frontend:1.0.0
docker push jayantsingh89/food-ordering-frontend:latest
```

### Part B — Kubernetes Manifests (`k8s/`)

| File | Resource | Purpose |
|---|---|---|
| `k8s/00-namespace.yaml` | Namespace `food-ordering` | Isolated namespace for application workloads |
| `k8s/01-configmap.yaml` | ConfigMap `food-ordering-config` | `DB_HOST`, `DB_PORT`, `DB_NAME`, `SERVER_PORT`, `SPRING_DATASOURCE_URL` |
| `k8s/02-secret.yaml` | Secret `food-ordering-secret` | MySQL root/user credentials and datasource credentials |
| `k8s/03-database-pvc.yaml` | PVC `mysql-pvc` | `1Gi` `ReadWriteOnce` persistent volume using cluster default StorageClass |
| `k8s/04-database.yaml` | Deployment + ClusterIP Service `mysql` | MySQL 8.0 with PVC mount, resource limits, and `mysqladmin ping` probes |
| `k8s/05-backend.yaml` | Deployment + ClusterIP Service `backend` | Spring Boot API with `/health` probes, resource requests/limits, Prometheus annotations |
| `k8s/06-frontend.yaml` | Deployment + NodePort Service `frontend` | Angular + Nginx UI exposed on NodePort `30080` |
| `k8s/07-ingress.yaml` | Ingress `food-ordering-ingress` | NGINX Ingress routing `/` to `frontend:80` |

#### Deploy & Verify

```bash
# Enable NGINX Ingress on Minikube (if not already enabled)
minikube addons enable ingress

# Apply manifests
kubectl apply -f k8s/00-namespace.yaml \
  -f k8s/01-configmap.yaml \
  -f k8s/02-secret.yaml \
  -f k8s/03-database-pvc.yaml \
  -f k8s/04-database.yaml \
  -f k8s/05-backend.yaml \
  -f k8s/06-frontend.yaml \
  -f k8s/07-ingress.yaml

# Verify workloads, services, PVC, and ingress
kubectl get pods -n food-ordering
kubectl get svc -n food-ordering
kubectl get pvc -n food-ordering
kubectl get ingress -n food-ordering
```

#### Application Access URLs

- **Port-Forward (works reliably on Windows/Docker Desktop Minikube):**
  ```bash
  kubectl port-forward -n food-ordering svc/frontend 8080:80
  # Open http://localhost:8080
  ```
- **Minikube Service / NodePort (`30080`):**
  ```bash
  minikube service frontend -n food-ordering --url
  ```
- **NGINX Ingress:** `http://$(minikube ip)/` (or via `minikube tunnel`)

#### API Verification Commands

```bash
# Menu retrieval
curl http://localhost:8080/api/menu

# Submit a demo order (persisted to MySQL)
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{"items":[{"id":1,"name":"Margherita Pizza","price":249}]}'

# List persisted demo orders from MySQL
curl http://localhost:8080/api/orders

# Backend health & Prometheus metrics
curl http://localhost:8080/api/health
curl http://localhost:8080/actuator/prometheus | head -n 30
```

---

## Q2 — Performance Monitoring, Dashboarding & Alerting

### Part A — Prometheus Scrape Configuration & PromQL Queries

Spring Boot Actuator exposes metrics at `/actuator/prometheus` with histogram buckets enabled via:
```properties
management.metrics.distribution.percentiles-histogram.http.server.requests=true
management.metrics.distribution.slo.http.server.requests=50ms,100ms,250ms,500ms,1s,2s,5s
```

`prometheus/prometheus.yml` scrapes the backend Kubernetes Service DNS `backend.food-ordering.svc.cluster.local:8080` at `/actuator/prometheus` every `15s`, along with `kube-state-metrics.monitoring.svc.cluster.local:8080`.

#### Deploy Monitoring Stack

```bash
kubectl apply -f k8s/monitoring/00-monitoring-namespace.yaml
kubectl create configmap prometheus-config \
  --from-file=prometheus.yml=prometheus/prometheus.yml \
  -n monitoring --dry-run=client -o yaml | kubectl apply -f -
kubectl create configmap grafana-dashboard-json \
  --from-file=food-ordering-performance.json=monitoring/grafana-dashboard.json \
  -n monitoring --dry-run=client -o yaml | kubectl apply -f -
kubectl apply -f k8s/monitoring/01-kube-state-metrics.yaml \
  -f k8s/monitoring/02-prometheus.yaml \
  -f k8s/monitoring/03-grafana.yaml
```

#### Access Prometheus & Grafana

```bash
# Prometheus UI -> http://localhost:9090
kubectl port-forward -n monitoring svc/prometheus 9090:9090

# Grafana UI -> http://localhost:3000 (admin / admin)
kubectl port-forward -n monitoring svc/grafana 3000:3000
```

#### Required PromQL Queries & Explanations

1. **HTTP Request Rate**
   ```promql
   sum(rate(http_server_requests_seconds_count[5m]))
   ```
   Computes the per-second rate of all HTTP requests handled by the Spring Boot backend averaged over a 5-minute window, summed across all endpoints, HTTP methods, and status codes.

2. **95th Percentile HTTP Response Latency**
   ```promql
   histogram_quantile(
     0.95,
     sum by (le) (
       rate(http_server_requests_seconds_bucket[5m])
     )
   )
   ```
   Aggregates per-bucket request rates across all labels except `le` (bucket upper bound) over 5 minutes and estimates the 95th percentile response time in seconds. Under normal load, observed P95 was `~0.014s` (`14ms`); during the controlled slow-request test (`delayMs=1500`), P95 rose to `~1.75s`.

3. **HTTP 5xx Response Rate**
   ```promql
   sum(rate(http_server_requests_seconds_count{status=~"5.."}[5m]))
   ```
   Filters HTTP request counters for `5xx` server error status codes and computes the error rate per second over a 5-minute window (returns empty/zero when no 5xx errors occur).

---

### Part B — Grafana Dashboard

- **Dashboard Name:** `Food Ordering Application Performance`
- **Exported JSON:** [`monitoring/grafana-dashboard.json`](monitoring/grafana-dashboard.json)
- **Panels:**
  1. **HTTP Request Rate** (`timeseries`, `reqps`) — `sum(rate(http_server_requests_seconds_count[5m]))`
  2. **95th Percentile HTTP Response Latency** (`timeseries`, `s`, threshold line at `1s`) — `histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket[5m])))`
  3. **HTTP 5xx Response Rate** (`timeseries`, `reqps`) — `sum(rate(http_server_requests_seconds_count{status=~"5.."}[5m]))`
  4. **Backend Pod Availability / Readiness** (`stat`) — `sum(kube_pod_status_ready{namespace="food-ordering", pod=~"backend-.*", condition="true"})` and `up{job="food-ordering-spring"}`

---

### Part C — Latency Alert Rule

- **Rule Name:** `High P95 HTTP Latency - Food Ordering Backend`
- **Rule Group & Interval:** `food-ordering-latency-alerts`, evaluated every `30s`
- **Pending Duration (`for`):** `2m` (fires after 2 consecutive minutes above threshold)
- **Exported Config:** [`monitoring/grafana-alert-rule.json`](monitoring/grafana-alert-rule.json)
- **Alert Expression (with minimum-traffic guard):**
  ```promql
  histogram_quantile(
    0.95,
    sum by (le) (
      rate(http_server_requests_seconds_bucket[2m])
    )
  )
  and
  (sum(rate(http_server_requests_seconds_count[2m])) > 0.05)
  ```
- **Threshold:** `> 1` second
- **False-Alert Prevention:** The `and (sum(rate(http_server_requests_seconds_count[2m])) > 0.05)` clause ensures the alert only evaluates when there is active traffic (> 3 requests/minute). Combined with `noDataState: OK` and `execErrState: OK` in Grafana, idle/zero-traffic periods return empty data and stay `OK` instead of raising false `NaN` or `NoData` alerts.

#### Controlled Latency Test to Trigger Alert

```powershell
# Send controlled slow requests (1.5s delay) for ~2.5 minutes
$end = (Get-Date).AddSeconds(150)
while ((Get-Date) -lt $end) {
  Invoke-WebRequest -Uri "http://localhost:8080/api/menu?delayMs=1500" -UseBasicParsing | Out-Null
  Start-Sleep -Milliseconds 500
}
```

---

## Verification Evidence & Screenshots

Captured screenshots in `screenshots/`:

- `screenshots/01-frontend-app.png` — Campus Eats Angular UI displaying menu items from the backend
- `screenshots/02-prometheus-targets.png` — Prometheus Targets showing `food-ordering-spring`, `kube-state-metrics`, and `prometheus` all `UP`
- `screenshots/03-prometheus-query1-rate.png` — PromQL Query 1 (HTTP request rate)
- `screenshots/04-prometheus-query2-p95.png` — PromQL Query 2 (95th percentile HTTP response latency)
- `screenshots/05-prometheus-query3-5xx.png` — PromQL Query 3 (HTTP 5xx response rate)
- `screenshots/06-grafana-dashboard.png` — Grafana `Food Ordering Application Performance` dashboard panels
- `screenshots/07-grafana-alert-rule.png` — Grafana alert rule configuration and evaluation state
