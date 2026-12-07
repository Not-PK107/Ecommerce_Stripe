# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.1](https://github.com/Not-PK107/Ecommerce_Stripe/compare/v1.0.0...v1.0.1) (2026-12-07)


### Bug Fixes

* **backend:** use build_path key in app-config.json for Catalyst AppSail CLI deploy ([145096b](https://github.com/Not-PK107/Ecommerce_Stripe/commit/145096bb8b387611ae58e90de31b4c6ee6f3b3fe))


### Performance Improvements

* cache product catalog, prefetch storefront products, and add favicon ([33f0261](https://github.com/Not-PK107/Ecommerce_Stripe/commit/33f026136ffa91ee72e5d0201327a06ca66f486d))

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
