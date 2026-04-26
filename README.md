# Distributed Rate-Limiter & API Gateway

> Spring Boot 3.3 · Java 21 · Redis · Resilience4j · Prometheus · Grafana · Docker

A production-ready API Gateway that enforces **per-client rate limiting** using three pluggable algorithms implemented as reactive WebFilter chains, with full observability via Prometheus and Grafana.

---

## Table of Contents

- [Architecture](#architecture)
- [Features](#features)
- [Tech Stack](#tech-stack)
- [Prerequisites](#prerequisites)
- [Quick Start (Docker — recommended)](#quick-start-docker--recommended)
- [Local Development (without Docker)](#local-development-without-docker)
- [Configuration Reference](#configuration-reference)
- [Rate Limiting Algorithms](#rate-limiting-algorithms)
- [API Endpoints](#api-endpoints)
- [Prometheus Metrics](#prometheus-metrics)
- [Grafana Dashboard](#grafana-dashboard)
- [Testing](#testing)
- [Publishing to GitHub](#publishing-to-github)
- [Project Structure](#project-structure)
- [Troubleshooting](#troubleshooting)

---

## Architecture

```
Clients (A, B, C)
      │
      ▼
┌─────────────────────────────────────────────────────┐
│              Spring Boot Gateway  :8080              │
│                                                     │
│  ① RateLimitFilter (Order -100)                     │
│     └─ Resolves clientId (API key > Bearer > IP)    │
│     └─ RateLimiterRegistry → picks algorithm        │
│     └─ Checks Redis sliding-window / token / leaky  │
│     └─ 429 on reject │ forwards on allow            │
│                       │                             │
│  ② MetricsFilter (Order -90)                        │
│     └─ Records latency histogram + request counter  │
│                       │                             │
│  ③ Spring Cloud Gateway Routes                      │
│     └─ /users/**   → Resilience4j CB → users-svc   │
│     └─ /orders/**  → Resilience4j CB → orders-svc  │
│     └─ /products/**→ Resilience4j CB → products-svc│
└─────────────────────────────────────────────────────┘
      │                        │
      ▼                        ▼
  Redis :6379            Prometheus :9090
  (counters)             (scrapes /actuator/prometheus)
                               │
                               ▼
                         Grafana :3000
                         (dashboards)
```

---

## Features

| Feature | Detail |
|---|---|
| **Sliding-Window Counter** | Redis sorted set; O(log N) per request; ~2–4 ms overhead |
| **Token Bucket** | Burst-friendly; constant refill rate; state in Redis strings |
| **Leaky Bucket** | Strict constant output rate; zero bursting |
| **Per-route config** | Different algorithm + limit per route via `application.yml` |
| **Client resolution** | `X-API-Key` header > Bearer prefix > IP address |
| **Circuit Breaker** | Resilience4j per route; OPEN → fallback handler |
| **Fail-Open** | If Redis is unreachable, requests pass through |
| **Prometheus metrics** | Rejection rate, latency percentiles, overhead histograms |
| **Grafana dashboard** | Auto-provisioned; 10 panels; 5 ms overhead SLO |
| **Admin API** | Reset counters, inspect config, live status |
| **Java 21** | Virtual threads ready; `--enable-preview` |
| **Docker Compose** | One command to start the entire stack |

---

## Tech Stack

| Technology | Version | Purpose |
|---|---|---|
| Java | 21 (LTS) | Runtime + virtual threads |
| Spring Boot | 3.3.5 | Application framework |
| Spring Cloud Gateway | 2023.0.3 | Reactive API gateway |
| Spring Data Redis | 3.3.x | Redis reactive client (Lettuce) |
| Resilience4j | 2.2.0 | Circuit breaker + retry |
| Micrometer Prometheus | 1.13.x | Metrics export |
| Redis | 7.2 | Rate-limit state store |
| Prometheus | 2.50 | Metrics collection |
| Grafana | 10.4 | Dashboards |
| Docker Compose | 3.9 | Container orchestration |

---

## Prerequisites

Install these tools before proceeding:

### 1. Java 21

```bash
# Option A — SDKMAN (recommended, works on Mac/Linux/WSL)
curl -s "https://get.sdkman.io" | bash
source ~/.sdkman/bin/sdkman-init.sh
sdk install java 21.0.3-tem
sdk use java 21.0.3-tem
java -version   # should print: openjdk version "21"

# Option B — Direct download
# https://adoptium.net/temurin/releases/?version=21
```

### 2. Maven 3.9+

```bash
# Via SDKMAN
sdk install maven 3.9.6
mvn -version    # should print: Apache Maven 3.9.6
```

### 3. Docker Desktop

Download and install from: https://www.docker.com/products/docker-desktop

```bash
docker --version        # Docker version 25+
docker compose version  # Docker Compose version v2.x
```

### 4. Git

```bash
git --version   # git version 2.x
```

### 5. IntelliJ IDEA (recommended IDE)

Download Community edition (free) from: https://www.jetbrains.com/idea/download

**Install these plugins in IntelliJ:**
- Lombok (required — enables `@Data`, `@Slf4j`, etc.)
- Spring Boot (optional but helpful)
- Docker (optional, for managing containers from IDE)

---

## Quick Start (Docker — recommended)

This starts the **full stack** (Gateway + Redis + Prometheus + Grafana + mock services) with a single command.

```bash
# 1. Clone the project
git clone https://github.com/YOUR_USERNAME/api-gateway.git
cd api-gateway

# 2. Build the application JAR
./mvnw clean package -DskipTests

# 3. Start everything
docker compose up --build -d

# 4. Wait ~30 seconds for all services to be healthy
docker compose ps        # all should show "healthy" or "running"

# 5. Verify the gateway is up
curl http://localhost:8080/actuator/health
# Expected: {"status":"UP",...}
```

**Services available after startup:**

| Service | URL | Credentials |
|---|---|---|
| API Gateway | http://localhost:8080 | — |
| Grafana | http://localhost:3000 | admin / admin |
| Prometheus | http://localhost:9090 | — |
| Redis Insight | http://localhost:5540 | — |
| Actuator (health) | http://localhost:8080/actuator/health | — |
| Actuator (metrics) | http://localhost:8080/actuator/prometheus | — |

---

## Local Development (without Docker)

Use this when you want to run the gateway from IntelliJ and modify code with hot-reload.

### Step 1 — Start Redis only via Docker

```bash
docker run -d --name gateway-redis -p 6379:6379 redis:7.2-alpine
```

### Step 2 — Open in IntelliJ

1. Open IntelliJ IDEA → **File → Open** → select the `api-gateway` folder
2. IntelliJ will detect the Maven project and import dependencies automatically
3. Enable annotation processing: **Settings → Build → Compiler → Annotation Processors → Enable**
4. Wait for indexing to finish (~1–2 minutes on first open)

### Step 3 — Run the application

**Option A — From IntelliJ:**
- Open `ApiGatewayApplication.java`
- Click the green ▶ button next to the `main` method
- The gateway starts on port 8080

**Option B — From terminal:**
```bash
./mvnw spring-boot:run
```

### Step 4 — Verify startup

```bash
curl http://localhost:8080/actuator/health
# {"status":"UP","components":{"redis":{"status":"UP"},...}}
```

---

## Configuration Reference

All configuration lives in `src/main/resources/application.yml`.

### Rate Limiting

```yaml
rate-limit:
  default-algorithm: sliding_window   # global algorithm
  default-limit: 100                  # requests per window
  default-window-seconds: 60          # window size in seconds
  fail-open: true                     # allow traffic if Redis is down

  routes:
    users:                            # matches first segment of path: /users/**
      algorithm: sliding_window
      limit: 60
      window-seconds: 60
    orders:
      algorithm: token_bucket
      limit: 30
      window-seconds: 60
    products:
      algorithm: leaky_bucket
      limit: 200
      window-seconds: 60
```

**To add a new route override**, simply add a new entry under `routes:` using the first path segment as the key.

### Circuit Breakers (Resilience4j)

```yaml
resilience4j:
  circuitbreaker:
    instances:
      users-cb:
        sliding-window-size: 10          # evaluate over last 10 calls
        minimum-number-of-calls: 5       # need at least 5 before opening
        failure-rate-threshold: 50       # open when 50%+ fail
        wait-duration-in-open-state: 10s # stay open for 10s then try half-open
```

### Upstream Service URLs

```yaml
gateway:
  services:
    users-url:    http://your-users-service:8081
    orders-url:   http://your-orders-service:8082
    products-url: http://your-products-service:8083
```

Or override via environment variables:
```bash
USERS_SERVICE_URL=http://real-users-service:8081 ./mvnw spring-boot:run
```

---

## Rate Limiting Algorithms

### Sliding Window Counter (default)

Stores a Redis Sorted Set. Each request is a member scored by its epoch-ms timestamp. On each request:
1. Prune members outside `[now - windowSeconds, now]`
2. Count remaining members
3. If count < limit → add member and allow
4. If count ≥ limit → reject with `Retry-After` = time until oldest member expires

**Best for:** Most APIs. Smooth, accurate, no burst spikes at window boundaries.

### Token Bucket

Stores two Redis values: token count and last-refill timestamp. Tokens accumulate at `limit / windowSeconds` tokens/second up to a max capacity. Each request consumes one token.

**Best for:** APIs where short bursts are acceptable (e.g. a mobile app sync that fires 10 requests at app launch).

### Leaky Bucket

Stores a queue depth and timestamp. Requests drain at a constant rate. New requests are rejected when the queue is full.

**Best for:** Protecting downstream services that can only handle a fixed steady-state rate (e.g. a legacy database wrapper).

### Switching Algorithms

Change the algorithm globally or per-route in `application.yml`:
```yaml
rate-limit:
  default-algorithm: token_bucket   # change global default
  routes:
    payments:
      algorithm: leaky_bucket       # strict for sensitive route
      limit: 10
      window-seconds: 60
```

---

## API Endpoints

### Gateway Routes (proxied to upstream services)

```
GET/POST/PUT/DELETE  /users/**      → users-service
GET/POST/PUT/DELETE  /orders/**     → orders-service
GET/POST/PUT/DELETE  /products/**   → products-service
```

**Rate-Limit Response Headers (on every response):**
```
X-RateLimit-Remaining: 42
X-RateLimit-Algorithm: sliding_window
X-RateLimit-Client:    key:my-api-key
```

**On rejection (HTTP 429):**
```json
{
  "status": 429,
  "error": "Too Many Requests",
  "message": "Rate limit exceeded. Retry after 15000 ms.",
  "route": "users",
  "algorithm": "sliding_window"
}
```
```
Retry-After: 15
```

### Admin Endpoints

```
GET    /admin/rate-limit/config           → current configuration
GET    /admin/rate-limit/status/{clientId}→ Redis keys for a client
DELETE /admin/rate-limit/reset/{clientId} → clear client's state
GET    /admin/rate-limit/health           → health + metrics count
```

### Fallback Endpoints (circuit breaker open)

```
ANY  /fallback/users     → 503 JSON response
ANY  /fallback/orders    → 503 JSON response
ANY  /fallback/products  → 503 JSON response
```

### Actuator

```
GET  /actuator/health      → component health (Redis, circuit breakers)
GET  /actuator/prometheus  → Prometheus scrape endpoint
GET  /actuator/metrics     → Micrometer metrics list
GET  /actuator/gateway     → registered routes
```

---

## Prometheus Metrics

All metrics are exposed at `/actuator/prometheus` and tagged with `application=api-gateway`.

| Metric | Type | Tags | Description |
|---|---|---|---|
| `gateway.requests.total` | Counter | route, status, method | Total requests through the gateway |
| `gateway.request.duration` | Histogram | route, status, method | End-to-end latency (ms) |
| `gateway.ratelimit.allowed.total` | Counter | route, algorithm | Requests allowed |
| `gateway.ratelimit.rejected.total` | Counter | route, algorithm | Requests rejected |
| `gateway.ratelimit.overhead.ms` | Histogram | route, algorithm | Rate-limit filter overhead |
| `gateway.active.requests` | Gauge | route | Current in-flight requests |
| `resilience4j_circuitbreaker_state` | Gauge | name | 0=Closed, 1=Open, 2=Half-Open |

**Key PromQL queries:**

```promql
# Rejection rate per route (per minute)
sum by (route) (rate(gateway_ratelimit_rejected_total[1m])) * 60

# p95 latency per route
histogram_quantile(0.95, sum by (le, route) (rate(gateway_request_duration_bucket[5m])))

# Rate-limit filter overhead p99 (target < 5ms)
histogram_quantile(0.99, sum by (le) (rate(gateway_ratelimit_overhead_ms_bucket[5m])))

# Circuit breaker open state
resilience4j_circuitbreaker_state == 1
```

---

## Grafana Dashboard

The dashboard is **auto-provisioned** when you run Docker Compose. No manual setup needed.

1. Open http://localhost:3000
2. Log in with `admin` / `admin`
3. Navigate to **Dashboards → API Gateway → Rate Limiter & Observability**

**Panels included:**
- Total requests per minute (stat)
- Rejections per minute (stat)
- p95 latency (stat)
- Rate-limit overhead p99 — SLO target < 5 ms (stat)
- Request rate by route (time series)
- Rejection rate by route (time series)
- Latency percentiles p50/p95/p99 by route (time series)
- Circuit breaker state by service (time series)
- HTTP status code breakdown (time series)
- Rate-limit overhead histogram by algorithm (time series)

---

## Testing

### Run unit tests

```bash
./mvnw test
```

Tests cover:
- `SlidingWindowRateLimiterTest` — allow, reject, fail-open scenarios
- `GatewayIntegrationTest` — actuator health, admin config, prometheus endpoint

### Manual rate-limit test script

```bash
chmod +x scripts/test-rate-limit.sh
./scripts/test-rate-limit.sh
```

This fires 70 requests to `/users` (limit=60) and 40 requests to `/orders` (limit=30), showing which were allowed (`.`) and rejected (`X`).

### Manual curl tests

```bash
# Test with API key
curl -H "X-API-Key: my-client" http://localhost:8080/users/get

# Fire 120 requests and watch 429s appear after 60
for i in $(seq 1 120); do
  echo -n "[$i] "
  curl -s -o /dev/null -w "HTTP %{http_code}\n" \
    -H "X-API-Key: load-test-key" \
    http://localhost:8080/users/get
done

# Check admin status for a client
curl http://localhost:8080/admin/rate-limit/status/key:my-client

# Reset rate-limit state for a client
curl -X DELETE http://localhost:8080/admin/rate-limit/reset/key:my-client

# Inspect Redis keys directly
docker exec -it gateway-redis redis-cli KEYS "ratelimit:*"
docker exec -it gateway-redis redis-cli ZCARD "ratelimit:sw:key:my-client:users"
```

---

## Publishing to GitHub

Follow these steps to create a GitHub repository and push the project.

### Step 1 — Create a GitHub account

If you don't have one: https://github.com/signup

### Step 2 — Create a new repository on GitHub

1. Go to https://github.com/new
2. Fill in:
   - **Repository name:** `api-gateway` (or any name you prefer)
   - **Description:** `Distributed Rate-Limiter & API Gateway — Spring Boot · Redis · Resilience4j · Prometheus`
   - **Visibility:** Public (so it's visible as a portfolio project)
   - **DO NOT** check "Add a README file" (we already have one)
   - **DO NOT** add `.gitignore` (we already have one)
3. Click **Create repository**
4. Copy the repository URL shown — it looks like:
   `https://github.com/YOUR_USERNAME/api-gateway.git`

### Step 3 — Configure Git on your machine

```bash
# Set your name and email (only needed once per machine)
git config --global user.name "Your Name"
git config --global user.email "your@email.com"

# Verify
git config --global --list
```

### Step 4 — Initialise Git in the project and push

```bash
# Navigate to the project folder
cd api-gateway

# Initialise a new git repository
git init

# Stage all files
git add .

# Make the first commit
git commit -m "feat: initial commit — distributed rate-limiter API gateway

- Sliding window, token bucket, leaky bucket algorithms
- Per-client per-route rate limiting via Redis
- Resilience4j circuit breaker with fallback handlers
- Prometheus metrics + Grafana dashboard (auto-provisioned)
- Docker Compose full stack (Redis, Prometheus, Grafana, Redis Insight)
- Java 21 + Spring Boot 3.3.5"

# Rename branch to 'main' (GitHub default)
git branch -M main

# Add your GitHub repository as the remote origin
git remote add origin https://github.com/YOUR_USERNAME/api-gateway.git

# Push to GitHub
git push -u origin main
```

### Step 5 — Verify on GitHub

Open `https://github.com/YOUR_USERNAME/api-gateway` in your browser. You should see all files including the README rendered on the front page.

### Step 6 — Add GitHub repository topics (for discoverability)

1. On your repository page, click the ⚙️ gear icon next to "About"
2. Add topics: `spring-boot`, `java`, `redis`, `rate-limiting`, `api-gateway`, `resilience4j`, `prometheus`, `grafana`, `docker`, `microservices`
3. Click **Save changes**

### Step 7 — Future updates (normal Git workflow)

```bash
# After making changes to the code:
git add .
git commit -m "feat: add per-client burst allowance config"
git push
```

### Troubleshooting Git Push

**Authentication error?** GitHub no longer accepts passwords for HTTPS pushes. Use a Personal Access Token:
1. Go to https://github.com/settings/tokens
2. Click **Generate new token (classic)**
3. Select scopes: `repo`
4. Copy the token
5. When Git asks for your password, paste the token instead

**Or use SSH (recommended for daily development):**
```bash
# Generate SSH key
ssh-keygen -t ed25519 -C "your@email.com"

# Copy the public key
cat ~/.ssh/id_ed25519.pub

# Add it to GitHub: https://github.com/settings/ssh/new

# Change remote to SSH
git remote set-url origin git@github.com:YOUR_USERNAME/api-gateway.git

# Test connection
ssh -T git@github.com
```

---

## Project Structure

```
api-gateway/
├── src/
│   ├── main/
│   │   ├── java/com/gateway/
│   │   │   ├── ApiGatewayApplication.java          ← Entry point
│   │   │   ├── config/
│   │   │   │   ├── GatewayConfig.java               ← Route definitions
│   │   │   │   ├── RedisConfig.java                 ← Lettuce connection pool
│   │   │   │   └── RateLimitProperties.java         ← @ConfigurationProperties
│   │   │   ├── filter/
│   │   │   │   ├── RateLimitFilter.java             ← Main gate (Order -100)
│   │   │   │   └── MetricsFilter.java               ← Latency recorder (Order -90)
│   │   │   ├── ratelimit/
│   │   │   │   ├── RateLimitAlgorithm.java          ← Strategy interface
│   │   │   │   ├── SlidingWindowRateLimiter.java    ← Primary algorithm
│   │   │   │   ├── TokenBucketRateLimiter.java      ← Burst-friendly
│   │   │   │   ├── LeakyBucketRateLimiter.java      ← Strict constant rate
│   │   │   │   └── RateLimiterRegistry.java         ← Algorithm selector
│   │   │   ├── model/
│   │   │   │   └── RateLimitResult.java             ← Immutable result record
│   │   │   ├── fallback/
│   │   │   │   └── FallbackController.java          ← Circuit-breaker fallback
│   │   │   └── controller/
│   │   │       └── RateLimitAdminController.java    ← Admin REST API
│   │   └── resources/
│   │       └── application.yml                      ← All configuration
│   └── test/
│       └── java/com/gateway/
│           ├── ratelimit/
│           │   └── SlidingWindowRateLimiterTest.java
│           └── integration/
│               └── GatewayIntegrationTest.java
├── grafana/
│   ├── dashboards/
│   │   └── api-gateway.json                         ← Auto-provisioned dashboard
│   └── provisioning/
│       ├── datasources/prometheus.yml
│       └── dashboards/dashboard.yml
├── scripts/
│   └── test-rate-limit.sh                           ← Load test script
├── docker-compose.yml                               ← Full stack
├── Dockerfile                                       ← Multi-stage build
├── prometheus.yml                                   ← Scrape config
├── pom.xml                                          ← Maven dependencies
└── README.md
```

---

## Troubleshooting

### Gateway won't start: "Unable to connect to Redis"

```bash
# Check Redis is running
docker ps | grep redis

# Restart Redis
docker compose restart redis

# Check Redis logs
docker compose logs redis
```

### `429` responses immediately on first request

The rate-limit window from a previous test run may still be active. Reset it:
```bash
curl -X DELETE http://localhost:8080/admin/rate-limit/reset/key:YOUR-API-KEY
# Or wipe all keys
docker exec -it gateway-redis redis-cli FLUSHDB
```

### `502 Bad Gateway` on /users, /orders, /products

The mock upstream services might not be running. Check:
```bash
docker compose ps
docker compose logs users-service
```

### Port 8080 already in use

```bash
# Find and kill the process using 8080
lsof -i :8080
kill -9 <PID>
```

### IntelliJ: "Cannot resolve symbol @Slf4j"

Lombok annotation processing is not enabled:
1. **Settings → Build, Execution, Deployment → Compiler → Annotation Processors**
2. Check **Enable annotation processing**
3. **File → Invalidate Caches → Invalidate and Restart**

### mvnw: Permission denied

```bash
chmod +x mvnw
./mvnw spring-boot:run
```

---

## License

MIT License — free to use for personal and commercial projects.

---

*Built with Spring Boot 3.3, Java 21, and ❤️*
