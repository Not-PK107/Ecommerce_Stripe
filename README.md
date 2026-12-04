# Catalyst Shop — Full-Stack E-commerce Storefront

**A split-architecture e-commerce storefront built with Spring Boot (Java 25), React + Vite, Zoho Catalyst DataStore, and Stripe Checkout.**

Catalyst Shop separates the storefront UI (`frontend/`) from the REST API (`backend/`) so each tier can be developed, scaled, and deployed independently. The React 19 + Vite 6 storefront manages browsing, category/search filtering, persistent shopping bags, and guest checkout without requiring sign-in, while the Spring Boot 4.1.2 backend handles customer records, cart persistence, order creation, inventory deduction, and INR payments through Stripe Checkout and signed webhooks backed by Zoho Catalyst DataStore.

[![CI](https://github.com/Not-PK107/Ecommerce_Stripe/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Not-PK107/Ecommerce_Stripe/actions/workflows/ci.yml)
[![Release](https://github.com/Not-PK107/Ecommerce_Stripe/actions/workflows/release.yml/badge.svg)](https://github.com/Not-PK107/Ecommerce_Stripe/actions/workflows/release.yml)
[![Latest Release](https://img.shields.io/github/v/release/Not-PK107/Ecommerce_Stripe?style=flat)](https://github.com/Not-PK107/Ecommerce_Stripe/releases)
[![Java](https://img.shields.io/badge/Java-25-ED8B00?style=flat&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.1.2-6DB33F?style=flat&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![React](https://img.shields.io/badge/React-19.1.0-149ECA?style=flat&logo=react&logoColor=white)](https://react.dev/)
[![Vite](https://img.shields.io/badge/Vite-6.3.5-646CFF?style=flat&logo=vite&logoColor=white)](https://vite.dev/)
[![Stripe](https://img.shields.io/badge/Stripe_Java-34.1.0-635BFF?style=flat&logo=stripe&logoColor=white)](https://stripe.com/docs)
[![Zoho Catalyst](https://img.shields.io/badge/Zoho_Catalyst-AppSail_%26_Slate-E42527?style=flat)](https://docs.catalyst.zoho.com/)

---

## Table of Contents

- [Architecture Overview](#architecture-overview)
- [Documentation Links](#documentation-links)
- [Getting Started](#getting-started)
  - [Prerequisites](#prerequisites)
  - [1. Clone and Configure Environment Variables](#1-clone-and-configure-environment-variables)
  - [2. Start the Backend API](#2-start-the-backend-api)
  - [3. Start the Frontend Storefront](#3-start-the-frontend-storefront)
  - [4. Run Tests and Production Builds](#4-run-tests-and-production-builds)
- [Key Features](#key-features)
- [Application Workflow & Folder Structure](#application-workflow--folder-structure)
  - [Checkout & Order Flow](#checkout--order-flow)
  - [REST API Endpoints](#rest-api-endpoints)
  - [Project Structure](#project-structure)
- [Configuration Notes](#configuration-notes)
- [Deployment](#deployment)
  - [1. Deploy Backend using Zoho Catalyst AppSail (`backend/`)](#1-deploy-backend-using-zoho-catalyst-appsail-backend)
  - [2. Deploy Frontend using Zoho Catalyst Slate (`frontend/`)](#2-deploy-frontend-using-zoho-catalyst-slate-frontend)
  - [3. Connect Frontend, Backend, and Stripe in Production](#3-connect-frontend-backend-and-stripe-in-production)
- [Troubleshooting](#troubleshooting)

---

## Architecture Overview

- **Frontend Storefront (`frontend/`):** React 19 + Vite 6 single-page application running on `http://localhost:2000` in development (`vite.config.js`). Communicates with the backend API via `src/api.js` using `VITE_API_BASE_URL` and `credentials: "include"`.
- **Backend REST API (`backend/`):** Spring Boot 4.1.2 (Java 25) application serving REST endpoints under `/api/products`, `/api/customers`, `/api/cart`, `/api/orders`, and `/api/payments` with centralized error handling (`GlobalExceptionHandler`).
- **Zoho Catalyst DataStore (`com.zoho.catalyst:java-sdk:2.5.0`):** `CatalystDataStoreService` persists `Product`, `Cartitem`, `Customer`, `Orders`, `Orderitem`, `Payment`, and `StripeEvent` rows. `CatalystConfig` and `CatalystRequestFilter` support both **AppSail request-header authentication** (`AuthHeaderProvider`) and **OAuth refresh-token initialization** (`ZCAuth`).
- **Stripe Checkout & Webhooks (`com.stripe:stripe-java:34.1.0`):** `PaymentService` creates INR Stripe Checkout Sessions (converting `BigDecimal` prices to paise), confirms payments after redirect (`/api/payments/confirm/{orderId}`), and processes signed webhook events (`/api/payments/webhook`) with idempotency tracking.

---

## Documentation Links

- [Spring Boot Documentation](https://docs.spring.io/spring-boot/index.html)
- [React Documentation](https://react.dev/reference/react)
- [Vite Documentation](https://vite.dev/guide/)
- [Stripe Checkout & Webhooks Documentation](https://docs.stripe.com/payments/checkout)
- [Zoho Catalyst AppSail Documentation](https://docs.catalyst.zoho.com/en/serverless/help/appsail/introduction/)
- [Zoho Catalyst Slate Documentation](https://docs.catalyst.zoho.com/en/slate/help/introduction/)

---

## Getting Started

### Prerequisites

- **Java Development Kit (JDK)** `25` (configured in `backend/pom.xml`)
- **Maven Wrapper** (`backend/mvnw` / `backend/mvnw.cmd`, Apache Maven `3.10.0`)
- **Node.js** `20+` and **npm** (for `frontend/`)
- **Stripe Account** (Test Mode secret key, and optional Stripe CLI for local webhooks)
- **Zoho Catalyst Project** with the required DataStore tables (or `APP_CATALYST_ENABLED=false` for local in-memory product/cart fallback)
- **Zoho Catalyst CLI** (for deploying `backend/` to AppSail and `frontend/` to Slate)

### 1. Clone and Configure Environment Variables

```bash
git clone <repository-url>
cd Ecommerce_Stripe
cp backend/.env.example backend/.env
cp frontend/.env.example frontend/.env
```

#### Backend Environment Variables (`backend/.env`)

`DotenvEnvironmentPostProcessor` automatically loads `backend/.env` before Spring resolves `application.properties` placeholders, while external OS/AppSail environment variables always take precedence.

| Variable | Default / Required | Scope | Description |
| --- | --- | --- | --- |
| `SERVER_PORT` | `8080` | Server-only | Local Spring Boot HTTP port (overridden by `X_ZOHO_CATALYST_LISTEN_PORT` on AppSail). |
| `APP_CATALYST_ENABLED` | `true` | Server-only | Enables Catalyst DataStore for products and carts (`false` uses in-memory fallback for products/carts only). |
| `APP_FRONTEND_URL` | `http://localhost:2000` | Server-only | Frontend origin used by `PaymentService` for Stripe `success_url` and `cancel_url` redirects (`FRONTEND_URL` is also supported as an alias). |
| `APP_CORS_ALLOWED_ORIGIN` | `http://localhost:2000` | Server-only | Allowed frontend origin property defined in `application.properties`. |
| `ZOHO_CATALYST_AUTH_MODE` | `auto` | Server-only | Catalyst SDK auth mode: `auto` (OAuth if configured, else AppSail headers) or `appsail`. |
| `ZOHO_CATALYST_PROJECT_ID` | Required for OAuth mode | Server-only | Numeric Zoho Catalyst project ID. |
| `ZOHO_CATALYST_PROJECT_KEY` | Optional | Server-only | Zoho Catalyst project key / ZAID. |
| `ZOHO_CATALYST_PROJECT_DOMAIN` | `https://api.catalyst.zoho.in` | Server-only | Zoho Catalyst API domain for your data center. |
| `ZOHO_CATALYST_ENVIRONMENT` | `Development` | Server-only | Catalyst DataStore environment (`Development` or `Production`). |
| `ZOHO_CATALYST_CLIENT_ID` | Required for OAuth mode | Server-only | Catalyst SDK OAuth client ID (used outside AppSail). |
| `ZOHO_CATALYST_CLIENT_SECRET` | Required for OAuth mode | Server-only | Catalyst SDK OAuth client secret (used outside AppSail). |
| `ZOHO_CATALYST_REFRESH_TOKEN` | Required for OAuth mode | Server-only | Catalyst SDK refresh token (used outside AppSail). |
| `ZOHO_ACCOUNTS_URL` | `https://accounts.zoho.in` | Server-only | Zoho Accounts data center URL. |
| `STRIPE_SECRET_KEY` | Required | Server-only | Stripe secret key (`sk_test_...` / `sk_live_...`) for `StripeConfig`. |
| `STRIPE_WEBHOOK_SECRET` | Required for webhooks | Server-only | Stripe webhook signing secret (`whsec_...`) for `/api/payments/webhook`. |

#### Frontend Environment Variables (`frontend/.env`)

```env
VITE_API_BASE_URL=http://localhost:8080
```

| Variable | Required | Scope | Description |
| --- | --- | --- | --- |
| `VITE_API_BASE_URL` | Yes | Public (bundled) | Base URL of the Spring Boot API (e.g. `http://localhost:8080` locally or your AppSail URL in production, without a trailing slash). |

> **Security Warning:** Vite embeds `VITE_*` variables into client-side JavaScript. Never place `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET`, or Catalyst credentials in `frontend/.env`.

### 2. Start the Backend API

```bash
cd backend
./mvnw spring-boot:run
```

The backend API listens on [http://localhost:8080](http://localhost:8080).

To forward Stripe webhook events locally during development:

```bash
stripe listen --forward-to localhost:8080/api/payments/webhook
```

### 3. Start the Frontend Storefront

In a second terminal:

```bash
cd frontend
npm install
npm run dev
```

Open [http://localhost:2000](http://localhost:2000) in your browser (`vite.config.js` binds strictly to `localhost:2000`).

### 4. Run Tests and Production Builds

Run the backend unit and controller test suite (14 test classes):

```bash
cd backend
./mvnw test
```

Package the standalone backend JAR:

```bash
cd backend
./mvnw clean package -DskipTests
```

Build and preview the frontend production bundle:

```bash
cd frontend
npm run build
npm run preview
```

---

## Key Features

### Storefront & Discovery
- **Product Catalog (`/api/products`):** Browse active products with category tabs, live keyword search, stock status, and INR formatting. Supports Catalyst `Product` DataStore persistence or an in-memory fallback pre-seeded with 4 sample electronics products when `APP_CATALYST_ENABLED=false`.
- **Product CRUD:** Full REST endpoints to create, retrieve, update, and soft-delete (`active = false`) products.

### Guest Checkout & Customer Records
- **No Sign-In Required (`/api/customers`):** Shoppers check out directly by entering their full name, email address, 10-digit phone number, and delivery address in the checkout modal. On submission, the storefront creates a customer record (`POST /api/customers`) or reuses and updates an existing customer by email (`POST /api/customers/login` + `PUT /api/customers/{customerId}` on `409 Conflict`).

### Shopping Bag & Cart Sync
- **Slide-Over Shopping Bag (`/api/cart`):** Persistent cart stored in browser `localStorage` (`catalyst-shop-cart`) and synchronized to Catalyst `Cartitem` rows at checkout, with stock checks and `BigDecimal` subtotal calculation.

### Checkout, Orders & Stripe Payments
- **Order Creation & Fulfillment (`/api/orders`):** Converts the customer's server-side cart into `Orders` and `Orderitem` rows (`PENDING_PAYMENT`) with compensating cleanup if item insertion fails, supports cancellation (`CANCELLED`), and performs synchronized fulfillment (`PAID`) with stock deduction.
- **Stripe Checkout & Webhooks (`/api/payments`):** Creates INR Stripe Checkout Sessions (`mode=payment`, amounts in paise), verifies and fulfills orders on return (`POST /api/payments/confirm/{orderId}`), and verifies signed Stripe webhooks (`checkout.session.completed`, `checkout.session.async_payment_succeeded`, `checkout.session.async_payment_failed`) with idempotency stored in `StripeEvent`.

---

## Application Workflow & Folder Structure

### Checkout & Order Flow

1. Storefront loads active products via `GET /api/products` and lets shoppers add items to their bag in `localStorage`.
2. Clicking **Continue to checkout** opens the guest checkout modal directly—no sign-up or sign-in required.
3. Submitting name, email, phone, and delivery address resolves or updates the customer record (`POST /api/customers`, or `POST /api/customers/login` + `PUT /api/customers/{customerId}` if the email already exists) and syncs the bag to `/api/cart/{customerId}/items`.
4. The backend creates a `PENDING_PAYMENT` order (`POST /api/orders/{customerId}`), clears the server-side cart, and generates a Stripe Checkout Session (`POST /api/payments/checkout/{orderId}`) to redirect the browser to `checkoutUrl`.
5. On return to `/?checkout=success&orderId=<orderId>`, the frontend calls `POST /api/payments/confirm/{orderId}` (and Stripe independently delivers the signed `POST /api/payments/webhook` event) to mark the payment `PAID`, update the order status to `PAID`, and deduct product inventory.

### REST API Endpoints

| Domain | Endpoints | Purpose |
| --- | --- | --- |
| **Products** | `GET /api/products`, `GET /api/products/{id}`, `POST /api/products`, `PUT /api/products/{id}`, `DELETE /api/products/{id}` | List, inspect, create, update, and soft-delete products |
| **Customers** | `POST /api/customers`, `POST /api/customers/login`, `GET /api/customers`, `GET /api/customers/{customerId}`, `PUT /api/customers/{customerId}`, `DELETE /api/customers/{customerId}` | Register, log in by email, list, update, and delete customers |
| **Cart** | `GET /api/cart/{customerId}`, `POST /api/cart/{customerId}/items`, `PUT /api/cart/{customerId}/items/{productId}`, `DELETE /api/cart/{customerId}/items/{productId}` | Retrieve, add, update quantity, and remove cart items |
| **Orders** | `POST /api/orders/{customerId}`, `GET /api/orders/{orderId}`, `GET /api/orders/customer/{customerId}`, `PUT /api/orders/{orderId}/cancel` | Create, view, and cancel pending orders |
| **Payments** | `POST /api/payments/checkout/{orderId}`, `POST /api/payments/confirm/{orderId}`, `POST /api/payments/webhook` | Create Stripe Checkout sessions, confirm payments, and handle webhooks |

### Project Structure

```text
Ecommerce_Stripe/
├── .gitignore
├── README.md
├── backend/
│   ├── .catalystrc                                # Catalyst CLI project/environment association
│   ├── .env.example                               # Backend environment template
│   ├── app-config.json                            # Catalyst AppSail runtime & build configuration (Java 25)
│   ├── catalyst.json                              # Catalyst AppSail service definition ("Ecommerce")
│   ├── mvnw / mvnw.cmd                            # Maven Wrapper (Apache Maven 3.10.0)
│   ├── pom.xml                                    # Spring Boot 4.1.2, Stripe SDK, Catalyst Java SDK
│   └── src/
│       ├── main/
│       │   ├── java/com/example/ecommerce/
│       │   │   ├── ECommerceApplication.java
│       │   │   ├── config/                        # CatalystConfig, CatalystRequestFilter, CatalystRequestContext,
│       │   │   │                                  # DotenvEnvironmentPostProcessor, SecurityConfig, StripeConfig
│       │   │   ├── controller/                    # Product, Customer, Cart, Order, Payment controllers
│       │   │   ├── dto/                           # Request/response DTOs
│       │   │   ├── exception/                     # ApiErrorResponse, ConflictException, ResourceNotFoundException, GlobalExceptionHandler
│       │   │   ├── model/                         # Product, Cart, CartItem, Customer, Order, OrderItem, Payment
│       │   │   ├── repository/                    # Catalyst DataStore & in-memory repositories
│       │   │   └── service/                       # CatalystDataStoreService & domain services
│       │   └── resources/
│       │       ├── META-INF/spring.factories      # Registers DotenvEnvironmentPostProcessor
│       │       └── application.properties
│       └── test/java/com/example/ecommerce/       # 16 JUnit 5 / Mockito / MockMvc test classes
└── frontend/
    ├── .catalyst/slate-config.toml                # Catalyst Slate build settings (react-vite -> dist/)
    ├── .catalystrc                                # Catalyst CLI project/environment association
    ├── .env.example                               # Frontend Vite environment template
    ├── catalyst.json                              # Catalyst Slate app definition ("Ecommerce")
    ├── cli-config.json                            # Catalyst Slate local dev command
    ├── index.html                                 # Storefront HTML shell
    ├── package.json                               # React 19 + Vite 6 scripts and dependencies
    ├── vite.config.js                             # Dev server config (localhost:2000)
    └── src/
        ├── App.jsx                                # Storefront UI, bag drawer, guest checkout, Stripe flow
        ├── api.js                                 # Fetch wrapper using VITE_API_BASE_URL
        ├── main.jsx                               # React root mount
        └── styles.css                             # Storefront styles
```

---

## Configuration Notes

- **Catalyst DataStore Schema:** Create the following tables in Zoho Catalyst DataStore when `APP_CATALYST_ENABLED=true`:
  - `Product`: `prodName`, `prodDescription`, `prodPrice`, `prodQuantity`, `prodImage`, `prodCategory`, `active`
  - `Cartitem`: `customerId`, `productId`, `prodName`, `prodPrice`, `quantity`, `subtotal`
  - `Customer`: `customerName`, `email`, `phone`, `address`, `createdAt`
  - `Orders`: `customerId`, `totalAmount`, `orderStatus`, `orderDate`
  - `Orderitem`: `orderId`, `productId`, `prodName`, `prodPrice`, `quantity`, `subtotal`
  - `Payment`: `orderId`, `stripeSessionId`, `stripePaymentIntentId`, `amount`, `currency`, `paymentStatus`
  - `StripeEvent`: `eventId`, `processedAt`
- **Dual Catalyst Auth Modes (`CatalystConfig` & `CatalystRequestFilter`):** When deployed on Zoho Catalyst AppSail without OAuth refresh credentials (or with `ZOHO_CATALYST_AUTH_MODE=appsail`), `CatalystRequestFilter` initializes `CatalystSDK` per request from AppSail's `X-ZC-Admin-Cred-Type`, `X-ZC-Admin-Cred-Token`, and `X-ZC-ProjectId` headers. When running locally with `ZOHO_CATALYST_PROJECT_ID` and OAuth credentials set, `CatalystConfig` initializes `ZCProject` via `ZCAuth` (`ZCUserScope.ADMIN`).
- **Spring Security & CORS (`SecurityConfig`):** `SecurityConfig` configures `CorsConfigurationSource` (`allowCredentials(true)`) allowing comma-separated origin patterns from `APP_CORS_ALLOWED_ORIGIN` and `APP_FRONTEND_URL` (defaulting to `http://localhost:2000` when unset) whenever `APP_CORS_ENABLED=true` (the default for local development). When deployed behind Zoho Catalyst Authorized Domains, set `APP_CORS_ENABLED=false` so the Catalyst gateway injects CORS headers cleanly without duplicating `Access-Control-Allow-Origin`. It disables CSRF and permits all requests (`anyRequest().permitAll()`), so add endpoint access restrictions appropriate for your production exposure.

---

## Deployment

This repository is structured as **two independent applications** (`backend/` and `frontend/`) and is pre-configured for split deployment on **Zoho Catalyst** using **AppSail** for the Spring Boot backend and **Slate** for the React + Vite frontend.

### 1. Deploy Backend using Zoho Catalyst AppSail (`backend/`)

`backend/app-config.json` and `backend/catalyst.json` configure the Spring Boot service (`"Ecommerce"`) on Java 25 (`512` MB memory), automatically running `./mvnw clean package -DskipTests` and launching `E-commerce-0.0.1-SNAPSHOT.jar` on `--server.port=${X_ZOHO_CATALYST_LISTEN_PORT}`.

**Steps:**

1. Install and log in to the Zoho Catalyst CLI (`catalyst login`) and verify your target project in the [Zoho Catalyst Console](https://console.catalyst.zoho.in/).
2. Ensure all 7 DataStore tables (`Product`, `Cartitem`, `Customer`, `Orders`, `Orderitem`, `Payment`, `StripeEvent`) exist in your Catalyst project.
3. Navigate to the backend directory:
   ```bash
   cd backend
   ```
4. Confirm `catalyst.json` and `app-config.json` match your Catalyst project (or run `catalyst init` / link the `appsail` service to your project).
5. Configure the required production environment variables in your AppSail service settings (via Catalyst Console or `app-config.json` during deployment—never commit secrets to Git):
   - `APP_CATALYST_ENABLED=true`
   - `ZOHO_CATALYST_AUTH_MODE=auto` (or `appsail` to use AppSail request headers)
   - `ZOHO_CATALYST_ENVIRONMENT=Production` (or `Development`)
   - `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET`
   - `APP_FRONTEND_URL` (set to your deployed frontend URL once Slate is deployed)
6. Deploy the backend AppSail service:
   ```bash
   catalyst deploy
   ```
7. Copy the deployed **AppSail backend URL** from the Catalyst Console (e.g. `https://<appsail-domain>.catalystserverless.in`).

### 2. Deploy Frontend using Zoho Catalyst Slate (`frontend/`)

`frontend/catalyst.json` and `frontend/.catalyst/slate-config.toml` configure the React + Vite storefront (`"Ecommerce"`) to install dependencies (`npm install`), build (`npm run build`), and serve the static output from `dist/`.

**Steps:**

1. Push the repository to GitHub (or prepare a local Slate deployment from `frontend/`).
2. Set `VITE_API_BASE_URL` to your deployed **AppSail backend URL** (without a trailing slash):
   - **Deploying via Catalyst Console (GitHub):** Open your Catalyst project -> **Slate** -> connect your GitHub repository, set the **Root Directory** to `frontend`, build command to `npm run build`, build path to `dist`, and add `VITE_API_BASE_URL=https://<appsail-domain>.catalystserverless.in` in Slate environment variables before deploying.
   - **Deploying via Catalyst CLI (`frontend/`):** Set `VITE_API_BASE_URL` in `frontend/.env` (or export it in your shell), verify `frontend/catalyst.json` `source` points to your local `frontend` directory (or re-link with `catalyst init`), then run:
     ```bash
     cd frontend
     catalyst deploy
     ```
3. Copy the deployed **Slate frontend URL** once the build completes.

### 3. Connect Frontend, Backend, and Stripe in Production

1. **Update Stripe Redirect URLs on Backend:** Set `APP_FRONTEND_URL` in the AppSail backend environment variables to your deployed Slate frontend URL so Stripe Checkout redirects back to `https://<slate-domain>/?checkout=success&orderId=...`.
2. **Configure Stripe Webhook Endpoint:** In the Stripe Dashboard, add a webhook endpoint pointing to `https://<appsail-domain>/api/payments/webhook` subscribed to `checkout.session.completed`, `checkout.session.async_payment_succeeded`, and `checkout.session.async_payment_failed`, then update `STRIPE_WEBHOOK_SECRET` in AppSail.
3. **Cross-Origin Requests (CORS):** Add your deployed Slate domain to **Catalyst Console → Authentication → Authorized Domains** with **CORS** enabled, and set `APP_CORS_ENABLED=false` in AppSail environment variables (while keeping `APP_FRONTEND_URL` and `APP_CORS_ALLOWED_ORIGIN` set for local development and Stripe redirects). See [CHANGELOG.md](CHANGELOG.md) for release history.

**Important:** Keep Stripe keys, Catalyst credentials, and `.env` files out of version control. Only `backend/.env.example` and `frontend/.env.example` should be committed.

---

## Troubleshooting

- **Backend fails to start with `stripe.secret-key` placeholder error:**
  Ensure `STRIPE_SECRET_KEY` is set in `backend/.env` (local) or AppSail environment variables (production). Remember OS/IDE environment variables override `backend/.env`.
- **Frontend shows `"Could not connect to the shop API"`:**
  Verify `frontend/.env` (or Slate build env) sets `VITE_API_BASE_URL` to the running backend URL (`http://localhost:8080` locally, without a trailing slash) and rebuild/restart Vite (`npm run dev` or `npm run build`).
- **CORS errors when frontend and backend are on different origins:**
  Verify `APP_CORS_ALLOWED_ORIGIN` and `APP_FRONTEND_URL` in `backend/.env` (or AppSail environment variables) include your exact frontend origin (e.g. `http://localhost:2000` locally or `https://<slate-domain>` in production), and restart the Spring Boot backend after changing `SecurityConfig`.
- **Catalyst errors on Customer, Order, or Payment endpoints:**
  Setting `APP_CATALYST_ENABLED=false` only enables in-memory fallbacks for `ProductRepository` and `CartRepository`. `CustomerRepository`, `OrderRepository`, and `PaymentRepository` always require `APP_CATALYST_ENABLED=true` with valid Catalyst DataStore tables and either OAuth credentials or AppSail request headers.
- **Stripe webhook returns `400 Bad Request` (`Missing Stripe signature` / `Invalid Stripe signature`):**
  Verify `STRIPE_WEBHOOK_SECRET` matches the active `stripe listen` secret (locally) or the Stripe Dashboard endpoint signing secret (in production).
