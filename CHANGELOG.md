# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.1.0](https://github.com/Not-PK107/Ecommerce_Stripe/compare/v1.0.0...v1.1.0) (2026-12-08)


### Features

* migrate product images to Catalyst Stratus and use backend prodImage in frontend ([8b1306a](https://github.com/Not-PK107/Ecommerce_Stripe/commit/8b1306ab232499e6b93606ef9ace3e0f9637e184))


### Bug Fixes

* **backend:** use build_path key in app-config.json for Catalyst AppSail CLI deploy ([145096b](https://github.com/Not-PK107/Ecommerce_Stripe/commit/145096bb8b387611ae58e90de31b4c6ee6f3b3fe))
* **ci:** stabilize ProductServiceTest async refresh, format App.jsx, and update footer test ([029d326](https://github.com/Not-PK107/Ecommerce_Stripe/commit/029d326c9c2fb0f1f1ee0be4dc9f25ebbf043e37))
* remove remaining Unsplash fallbacks and add report-only CSP and COOP headers ([6c5b02e](https://github.com/Not-PK107/Ecommerce_Stripe/commit/6c5b02e2a884b7292815b9005006b354288886f9))
* serve backend favicon.ico and apply Prettier formatting ([0d2e0dc](https://github.com/Not-PK107/Ecommerce_Stripe/commit/0d2e0dc0a65dc3dd942b70d3a6c84210b9045e2d))


### Performance Improvements

* **backend:** bump AppSail container memory to 1024 MB and Xmx512m ([6ea2f24](https://github.com/Not-PK107/Ecommerce_Stripe/commit/6ea2f24ef0c8cee0407af1e9070d3136faab9133))
* **backend:** disable global lazy-initialization to preserve first-request latency ([afb61c2](https://github.com/Not-PK107/Ecommerce_Stripe/commit/afb61c24573290f9a0fafd908f4f42489de1804c))
* **backend:** enable Spring Boot AOT and tune JVM flags for faster startup ([2028c9f](https://github.com/Not-PK107/Ecommerce_Stripe/commit/2028c9f0a400aaaffc484079d8812d87ee4c6c51))
* **backend:** optimize Spring Boot startup and unpacked AppSail launch ([8ac9046](https://github.com/Not-PK107/Ecommerce_Stripe/commit/8ac904640afa7ae9ff28aa6e7698b8771915a7d9))
* cache product catalog, prefetch storefront products, and add favicon ([33f0261](https://github.com/Not-PK107/Ecommerce_Stripe/commit/33f026136ffa91ee72e5d0201327a06ca66f486d))
* **frontend:** inline CSS, non-blocking fonts, preload products API, Stratus preconnect ([472c148](https://github.com/Not-PK107/Ecommerce_Stripe/commit/472c148d1e5b0ee6a01797d3c52a5fc0799d1a18))

## [Unreleased]

## [1.0.0] - 2026-12-04

### Added
- React 19 + Vite 6 storefront (`frontend/`) with category/search filtering, persistent cart drawer, guest checkout form validation, and Stripe Checkout redirect handling.
- Spring Boot 4.1.2 REST API (`backend/`) on Java 25 covering product catalog, cart management, customer records, order lifecycle, inventory deduction, and idempotent Stripe Checkout / webhook processing.
- Zoho Catalyst DataStore persistence (`Product`, `Cartitem`, `Customer`, `Orders`, `Orderitem`, `Payment`, `StripeEvent`) with dual OAuth/AppSail request-header authentication and expanded electronics catalog.
- Frontend tooling and test coverage with ESLint, Prettier, Vitest, and React Testing Library, plus JUnit 5 and MockMvc backend test suites.
- GitHub Actions CI workflow (`.github/workflows/ci.yml`) and tag-triggered release workflow (`.github/workflows/release.yml`).
- Configurable `APP_CORS_ENABLED` toggle in `SecurityConfig` so Catalyst Authorized Domains can manage gateway CORS headers without duplicate browser headers.

### Fixed
- Resolved duplicate `Access-Control-Allow-Origin` and `Access-Control-Allow-Credentials` response headers between Catalyst Gateway Authorized Domains and Spring Security on AppSail deployments.
- Ignored environment-specific `.catalystrc` and `.env.*` files from version control.

[Unreleased]: https://github.com/Not-PK107/Ecommerce_Stripe/compare/v1.0.0...HEAD
[1.0.0]: https://github.com/Not-PK107/Ecommerce_Stripe/releases/tag/v1.0.0
