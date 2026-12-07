# Catalyst Shop

**Full-stack e-commerce storefront built with React 19 + Vite, Spring Boot (Java 25), Zoho Catalyst (Slate, AppSail, DataStore), and Stripe Checkout.**

[![CI](https://github.com/Not-PK107/Ecommerce_Stripe/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Not-PK107/Ecommerce_Stripe/actions/workflows/ci.yml)
[![Release](https://github.com/Not-PK107/Ecommerce_Stripe/actions/workflows/release.yml/badge.svg)](https://github.com/Not-PK107/Ecommerce_Stripe/actions/workflows/release.yml)
[![Latest Release](https://img.shields.io/github/v/release/Not-PK107/Ecommerce_Stripe?style=flat)](https://github.com/Not-PK107/Ecommerce_Stripe/releases)
[![Crafted with Catalyst](https://img.shields.io/badge/Crafted%20with-Catalyst-2c4132?style=flat&logo=zoho&logoColor=white)](https://catalyst.zoho.com/pricing.html)


## Architecture

- **`frontend/` (Zoho Catalyst Slate):** React 19 + Vite 6 storefront with category filtering, search, price sorting, quick-view modal, persistent `localStorage` bag, and guest checkout.
- **`backend/` (Zoho Catalyst AppSail):** Spring Boot 4.1.2 REST API (`/api/products`, `/api/customers`, `/api/cart`, `/api/orders`, `/api/payments`) with in-memory catalog caching, Catalyst DataStore persistence, and INR Stripe Checkout + signed webhook verification.

## Quick Start

### 1. Configure Environment

```bash
cp backend/.env.example backend/.env
cp frontend/.env.example frontend/.env
```

- **Backend (`backend/.env`):** Set `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET`, `APP_FRONTEND_URL` (`http://localhost:2000`), and `APP_CORS_ALLOWED_ORIGIN` (`http://localhost:2000`). Set `APP_CATALYST_ENABLED=false` to use the local in-memory fallback for products and carts, or provide your `ZOHO_CATALYST_*` credentials for DataStore.
- **Frontend (`frontend/.env`):** Set `VITE_API_BASE_URL=http://localhost:8080` (never place secrets in `VITE_*` variables).

### 2. Run Locally

```bash
# Terminal 1 — Backend (http://localhost:8080)
cd backend && ./mvnw spring-boot:run

# Terminal 2 — Frontend (http://localhost:2000)
cd frontend && npm install && npm run dev
```

Optional local Stripe webhook forwarding:

```bash
stripe listen --forward-to localhost:8080/api/payments/webhook
```

### 3. Tests & Builds

```bash
# Backend tests & JAR
cd backend && ./mvnw test && ./mvnw clean package -DskipTests

# Frontend lint, format, tests & production build
cd frontend && npm run lint && npm run format:check && npm test && npm run build
```

## Catalyst Deployment

This repository is split into two independent Catalyst services: **`backend/`** (AppSail) and **`frontend/`** (Slate).

### Prerequisites

1. **Install and authenticate the Catalyst CLI:**
   ```bash
   npm install -g zcatalyst-cli
   catalyst login
   ```
2. **Create the 7 Catalyst DataStore tables** in your project (`Development` and `Production` when promoted):
   - `Product`: `prodName`, `prodDescription`, `prodPrice`, `prodQuantity`, `prodImage`, `prodCategory`, `active`
   - `Cartitem`: `customerId`, `productId`, `prodName`, `prodPrice`, `quantity`, `subtotal`
   - `Customer`: `customerName`, `email`, `phone`, `address`, `createdAt`
   - `Orders`: `customerId`, `totalAmount`, `orderStatus`, `orderDate`
   - `Orderitem`: `orderId`, `productId`, `prodName`, `prodPrice`, `quantity`, `subtotal`
   - `Payment`: `orderId`, `stripeSessionId`, `stripePaymentIntentId`, `amount`, `currency`, `paymentStatus`
   - `StripeEvent`: `eventId`, `processedAt`
3. **Link to your Catalyst org and project** (skip if `.catalystrc` is already initialized for your project):
   ```bash
   catalyst init --org <orgId> -p <projectId> -ni
   ```

### 1. Deploy Backend on Catalyst AppSail (`backend/`)

`backend/catalyst.json` defines the `"Ecommerce"` AppSail service and `backend/app-config.json` configures Java 25 (`512` MB memory), `build_path: "./target"`, the `predeploy` script (`./mvnw clean package -DskipTests`), and startup command (`--server.port=${X_ZOHO_CATALYST_LISTEN_PORT}`).

1. **Configure AppSail environment variables** (via Catalyst Console → AppSail → `Ecommerce` → Configuration, or `env_variables` in `app-config.json` during deploy—never commit secrets to Git):
   - `APP_CATALYST_ENABLED=true`
   - `ZOHO_CATALYST_AUTH_MODE=auto` (uses OAuth credentials if provided, otherwise AppSail request headers)
   - `ZOHO_CATALYST_ENVIRONMENT=Development` (or `Production`)
   - `STRIPE_SECRET_KEY` and `STRIPE_WEBHOOK_SECRET`
   - `APP_FRONTEND_URL` and `APP_CORS_ALLOWED_ORIGIN` (your deployed Slate URL)
   - `APP_CORS_ENABLED=false` (recommended when Catalyst Authorized Domains handles CORS)
2. **Deploy the backend AppSail service:**
   ```bash
   cd backend
   catalyst deploy appsail --name Ecommerce -ni
   ```
3. **Verify the deployment:** Copy the printed AppSail URL (for example `https://<appsail-subdomain>.development.catalystappsail.in`) and verify `GET <appsail-url>/api/products` returns `200 OK`.

### 2. Deploy Frontend on Catalyst Slate (`frontend/`)

`frontend/catalyst.json` defines the `"Ecommerce"` Slate app and `frontend/.catalyst/slate-config.toml` configures `react-vite` (`npm install`, `npm run build`, output `dist/`).

1. **Set the backend API base URL** (without a trailing slash) in `frontend/.env.production` (or in Slate Console build environment variables if deploying from GitHub):
   ```env
   VITE_API_BASE_URL=https://<appsail-subdomain>.development.catalystappsail.in
   ```
2. **Build and deploy via Catalyst CLI** (or connect the GitHub repo in **Catalyst Console → Slate** with root directory `frontend`, build command `npm run build`, and build path `dist`):
   ```bash
   cd frontend
   npm run build
   catalyst deploy slate Ecommerce -ni
   ```
3. **Verify the storefront:** Open the deployed Slate URL (for example `https://<slate-subdomain>.onslate.in`) and confirm products load and `/favicon.svg` returns `200 OK`.

### 3. Connect Frontend, Backend, CORS & Stripe

1. **Authorize CORS on Catalyst:** In **Catalyst Console → Authentication → Whitelisting / Authorized Domains**, add your Slate URL (e.g. `https://<slate-subdomain>.onslate.in`) and enable CORS. Keep `APP_CORS_ENABLED=false` on AppSail so Spring does not emit duplicate `Access-Control-Allow-Origin` headers.
2. **Set Stripe Checkout redirect URLs:** Ensure `APP_FRONTEND_URL` (and `FRONTEND_URL` if set) on AppSail matches your exact Slate origin so Stripe redirects back to `https://<slate-subdomain>/?checkout=success&orderId=...`.
3. **Configure Stripe Webhook:** In the Stripe Dashboard, create a webhook endpoint pointing to `https://<appsail-subdomain>/api/payments/webhook` subscribed to `checkout.session.completed`, `checkout.session.async_payment_succeeded`, and `checkout.session.async_payment_failed`, and store its signing secret in `STRIPE_WEBHOOK_SECRET` on AppSail.
4. **Promote to Production (after verifying Development):** Promote DataStore tables and environment variables to Production in Catalyst, update `VITE_API_BASE_URL` and `ZOHO_CATALYST_ENVIRONMENT=Production`, then deploy with `--production -ni`.

## Security

- [Security Policy](SECURITY.md)
- [Zoho Catalyst Consumer Support](https://docs.zohocatalyst.com/help/contact-support.html)

## Documentation

- [Changelog](CHANGELOG.md) — Release history
