import { useEffect, useMemo, useRef, useState } from "react";
import { apiRequest } from "./api.js";
import PrivacyPolicyModal from "./PrivacyPolicyModal.jsx";
import {
  addItemToCart,
  getCachedProducts,
  getProductImage,
  getSavedCart,
  getSavedCheckoutDetails,
  getUnsplashSrcSet,
  hydrateProducts,
  isValidEmail,
  isValidName,
  processCheckoutReturn,
  resolveCheckoutCustomer as resolveCheckoutCustomerRequest,
  saveCachedProducts,
  syncCustomerCart,
  updateCartItemQuantity,
} from "./storeUtils.js";

const money = (amount) =>
  new Intl.NumberFormat("en-IN", {
    style: "currency",
    currency: "INR",
    maximumFractionDigits: 2,
  }).format(Number(amount) || 0);

function Icon({ name, size = 20 }) {
  const paths = {
    bag: (
      <>
        <path d="M5 8h14l1 13H4L5 8Z" />
        <path d="M9 9V6a3 3 0 0 1 6 0v3" />
      </>
    ),
    search: (
      <>
        <circle cx="11" cy="11" r="7" />
        <path d="m20 20-4-4" />
      </>
    ),
    arrow: (
      <>
        <path d="M5 12h14" />
        <path d="m13 6 6 6-6 6" />
      </>
    ),
    close: (
      <>
        <path d="m18 6-12 12M6 6l12 12" />
      </>
    ),
    plus: (
      <>
        <path d="M12 5v14M5 12h14" />
      </>
    ),
    minus: <path d="M5 12h14" />,
    check: <path d="m5 12 4 4L19 6" />,
    leaf: (
      <>
        <path d="M20 4c-9 0-15 4-15 11a5 5 0 0 0 5 5c7 0 11-6 10-16Z" />
        <path d="M5 20c3-5 7-8 12-11" />
      </>
    ),
    shield: (
      <>
        <path d="M12 3 5 6v6c0 5 3.5 8.5 7 9.5 3.5-1 7-4.5 7-9.5V6l-7-3Z" />
        <path d="m9.5 12 1.8 1.8L15 10" />
      </>
    ),
  };
  return (
    <svg
      aria-hidden="true"
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.7"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      {paths[name]}
    </svg>
  );
}

function App({ initialProductsRequest = null } = {}) {
  const initialCheckout = useMemo(() => getSavedCheckoutDetails(), []);
  const initialCachedProducts = useMemo(() => getCachedProducts(), []);
  const initialProductsRef = useRef(initialProductsRequest);
  const [products, setProducts] = useState(initialCachedProducts);
  const [cart, setCart] = useState(getSavedCart);
  const [loading, setLoading] = useState(initialCachedProducts.length === 0);
  const [loadError, setLoadError] = useState("");
  const [search, setSearch] = useState("");
  const [category, setCategory] = useState("Everything");
  const [sortOrder, setSortOrder] = useState("featured");
  const [selectedProduct, setSelectedProduct] = useState(null);
  const [privacyOpen, setPrivacyOpen] = useState(false);
  const [cartOpen, setCartOpen] = useState(false);
  const [checkoutOpen, setCheckoutOpen] = useState(false);
  const [checkoutBusy, setCheckoutBusy] = useState(false);
  const [notice, setNotice] = useState("");
  const [checkoutError, setCheckoutError] = useState("");
  const [checkoutName, setCheckoutName] = useState(initialCheckout.customerName);
  const [checkoutEmail, setCheckoutEmail] = useState(initialCheckout.email);
  const [checkoutAddress, setCheckoutAddress] = useState(initialCheckout.address);
  const [checkoutPhone, setCheckoutPhone] = useState(initialCheckout.phone);

  async function loadProducts({ showSpinner = true, bypassCache = false, prefetched = null } = {}) {
    try {
      if (showSpinner) {
        setLoading(true);
      }
      let items;
      if (prefetched) {
        const result = await prefetched;
        if (!result?.ok) {
          throw result?.error || new Error("Could not load products.");
        }
        items = result.items;
      } else {
        items = await apiRequest("/api/products", bypassCache ? { cache: "no-store" } : {});
      }
      const hydrated = hydrateProducts(items);
      setProducts(hydrated);
      saveCachedProducts(hydrated);
      setLoadError("");
      return hydrated;
    } catch (error) {
      setProducts((current) => {
        if (current.length === 0) {
          setLoadError(error.message);
        }
        return current;
      });
      return [];
    } finally {
      setLoading(false);
    }
  }

  function openCheckout() {
    setCartOpen(false);
    setCheckoutError("");
    setCheckoutOpen(true);
  }

  useEffect(() => {
    const prefetched = initialProductsRef.current;
    initialProductsRef.current = null;

    void loadProducts({ showSpinner: false, prefetched });

    void processCheckoutReturn({
      search: window.location.search,
      pathname: window.location.pathname,
      storage: window.localStorage,
      history: window.history,
      requestFn: apiRequest,
      onCartCleared: () => setCart([]),
      onProductsReload: () => loadProducts({ showSpinner: false, bypassCache: true }),
      onNotice: (message, durationMs) => {
        setNotice(message);
        if (durationMs > 0) {
          setTimeout(() => setNotice(""), durationMs);
        }
      },
    });
  }, []);

  // Sync cart to local storage for quick reload
  useEffect(() => {
    window.localStorage.setItem("catalyst-shop-cart", JSON.stringify(cart));
  }, [cart]);

  useEffect(() => {
    function handleKeyDown(event) {
      if (event.key !== "Escape") return;
      if (selectedProduct) {
        setSelectedProduct(null);
      } else if (privacyOpen) {
        setPrivacyOpen(false);
      } else if (checkoutOpen && !checkoutBusy) {
        setCheckoutOpen(false);
      } else if (cartOpen) {
        setCartOpen(false);
      }
    }
    window.addEventListener("keydown", handleKeyDown);
    return () => window.removeEventListener("keydown", handleKeyDown);
  }, [selectedProduct, privacyOpen, checkoutOpen, checkoutBusy, cartOpen]);

  const categories = useMemo(
    () => [
      "Everything",
      ...new Set(products.map((product) => product.prodCategory).filter(Boolean)),
    ],
    [products],
  );

  const visibleProducts = useMemo(() => {
    const query = search.trim().toLowerCase();
    const filtered = products.filter((product) => {
      const matchesCategory = category === "Everything" || product.prodCategory === category;
      const matchesSearch =
        !query ||
        [product.prodName, product.prodDescription, product.prodCategory]
          .filter(Boolean)
          .some((value) => value.toLowerCase().includes(query));
      return product.active !== false && matchesCategory && matchesSearch;
    });

    if (sortOrder === "price-asc") {
      return [...filtered].sort((a, b) => Number(a.prodPrice || 0) - Number(b.prodPrice || 0));
    }
    if (sortOrder === "price-desc") {
      return [...filtered].sort((a, b) => Number(b.prodPrice || 0) - Number(a.prodPrice || 0));
    }
    return filtered;
  }, [products, search, category, sortOrder]);

  const itemCount = cart.reduce((total, item) => total + item.quantity, 0);
  const cartTotal = cart.reduce(
    (total, item) => total + Number(item.prodPrice || 0) * item.quantity,
    0,
  );

  function addToCart(product) {
    const result = addItemToCart(cart, product);
    if (result.status === "out_of_stock") return;
    if (result.status === "stock_limit") {
      setNotice("You’ve reached the available stock for this item.");
      setTimeout(() => setNotice(""), 2600);
      return;
    }

    setCart(result.cart);
    setNotice(`${product.prodName} added to your bag.`);
    setTimeout(() => setNotice(""), 2600);
  }

  function changeQuantity(productId, amount) {
    setCart((current) => updateCartItemQuantity(current, products, productId, amount));
  }

  function removeFromCart(productId) {
    if (!productId) return;
    setCart((current) => current.filter((entry) => entry.productId !== productId));
  }

  // Synchronize entire cart to backend prior to order placement
  async function syncCart(customerId) {
    await syncCustomerCart(customerId, cart, apiRequest);
  }

  async function resolveCheckoutCustomer(details) {
    return resolveCheckoutCustomerRequest(details, apiRequest);
  }

  async function placeOrder(event) {
    event.preventDefault();
    const cleanName = checkoutName.trim();
    const cleanEmail = checkoutEmail.trim();
    const cleanAddr = checkoutAddress.trim();
    const cleanPh = checkoutPhone.trim();

    if (!cleanName) {
      setCheckoutError("Please enter your full name.");
      return;
    }
    if (/\d/.test(cleanName)) {
      setCheckoutError("Numbers are not allowed in the name field. Please enter letters only.");
      return;
    }
    if (!isValidName(cleanName)) {
      setCheckoutError("Name can only contain letters, spaces, periods, apostrophes, and hyphens.");
      return;
    }
    if (!cleanEmail) {
      setCheckoutError("Please enter your email address.");
      return;
    }
    if (!isValidEmail(cleanEmail)) {
      setCheckoutError("Please enter a valid email address (e.g. name@example.com).");
      return;
    }
    if (!cleanAddr) {
      setCheckoutError("Please enter your delivery address.");
      return;
    }
    if (!cleanPh) {
      setCheckoutError("Please enter your 10-digit contact phone number.");
      return;
    }
    if (/\D/.test(cleanPh) || cleanPh.length !== 10) {
      setCheckoutError("Phone number must contain only numbers and be exactly 10 digits.");
      return;
    }

    setCheckoutBusy(true);
    setCheckoutError("");
    try {
      const details = {
        customerName: cleanName,
        email: cleanEmail,
        phone: cleanPh,
        address: cleanAddr,
      };
      window.localStorage.setItem("catalyst-shop-checkout-details", JSON.stringify(details));

      const customer = await resolveCheckoutCustomer(details);
      const customerId = customer.customerId;

      // Ensure backend cart is completely up to date with bag before creating the order
      await syncCart(customerId);

      const order = await apiRequest(`/api/orders/${encodeURIComponent(customerId)}`, {
        method: "POST",
        body: JSON.stringify({ customerId }),
      });

      window.localStorage.setItem("catalyst-shop-pending-order", order.orderId);

      const payment = await apiRequest(
        `/api/payments/checkout/${encodeURIComponent(order.orderId)}`,
        { method: "POST" },
      );

      if (!payment.checkoutUrl)
        throw new Error("The payment service did not return a checkout link.");
      window.location.assign(payment.checkoutUrl);
    } catch (error) {
      setCheckoutError(error.message);
      setCheckoutBusy(false);
    }
  }

  return (
    <div className="store">
      <a className="skip-link" href="#main-content">
        Skip to content
      </a>

      <header className="site-header">
        <a className="wordmark" href="#" aria-label="catalyst shop home">
          <span className="wordmark-symbol" aria-hidden="true">
            c<span>.</span>
          </span>
          <span className="wordmark-copy">
            catalyst shop<small>EVERYDAY, CONSIDERED</small>
          </span>
        </a>
        <nav className="main-nav" aria-label="Main navigation">
          <a href="#shop">Shop all</a>
        </nav>

        <div className="header-actions">
          <button
            type="button"
            className="bag-button"
            onClick={() => setCartOpen(true)}
            aria-label={`Open bag, ${itemCount} items`}
          >
            <Icon name="bag" size={20} />
            <span>Bag</span>
            <span className="bag-count">{itemCount}</span>
          </button>
        </div>
      </header>

      <main id="main-content">
        <section className="shop-section" id="shop">
          <div className="shop-heading">
            <div>
              <h1>Products</h1>
            </div>
            <div className="shop-heading-right">
              <span className="product-total">
                {visibleProducts.length} {visibleProducts.length === 1 ? "product" : "products"}
              </span>
              <label className="sort-field">
                <span className="sr-only">Sort products</span>
                <select
                  value={sortOrder}
                  onChange={(event) => setSortOrder(event.target.value)}
                  aria-label="Sort products"
                >
                  <option value="featured">Featured</option>
                  <option value="price-asc">Price: Low to High</option>
                  <option value="price-desc">Price: High to Low</option>
                </select>
              </label>
              <label className="search-field">
                <Icon name="search" size={17} />
                <input
                  type="search"
                  placeholder="Find something..."
                  value={search}
                  onChange={(event) => setSearch(event.target.value)}
                  aria-label="Search products"
                />
              </label>
            </div>
          </div>

          <div className="category-list" aria-label="Product categories">
            {categories.map((item) => (
              <button
                type="button"
                key={item}
                className={`category-chip${category === item ? " selected" : ""}`}
                onClick={() => setCategory(item)}
              >
                {item}
              </button>
            ))}
          </div>

          {loading ? (
            <div className="loading-shell" role="status" aria-live="polite">
              <div className="loading-caption">
                <span className="loader" /> Gathering the good things…
              </div>
              <div className="product-grid" aria-hidden="true">
                {[0, 1, 2, 3].map((slot) => (
                  <div className="product-card skeleton-card" key={slot}>
                    <div className={`product-image image-tone-${slot} skeleton-block`} />
                    <div className="product-info">
                      <div className="skeleton-line skeleton-title" />
                      <div className="skeleton-line skeleton-copy" />
                      <div className="skeleton-line skeleton-meta" />
                    </div>
                  </div>
                ))}
              </div>
            </div>
          ) : loadError ? (
            <div className="state-card error-card">
              <span className="state-icon">!</span>
              <h2>We couldn’t reach the shop.</h2>
              <p>{loadError}</p>
              <button
                type="button"
                className="button button-outline"
                onClick={() => window.location.reload()}
              >
                Try again
              </button>
            </div>
          ) : visibleProducts.length ? (
            <div className="product-grid">
              {visibleProducts.map((product, index) => {
                const imgSrc = getProductImage(product);
                return (
                  <article className="product-card" key={product.productId}>
                    <div className={`product-image image-tone-${index % 4}`}>
                      <button
                        type="button"
                        className="product-image-trigger"
                        onClick={() => setSelectedProduct(product)}
                        aria-label={`View ${product.prodName} details`}
                      >
                        {imgSrc && (
                          <img
                            src={imgSrc}
                            srcSet={getUnsplashSrcSet(imgSrc)}
                            sizes="(max-width: 650px) 46vw, (max-width: 950px) 31vw, 23vw"
                            width="400"
                            height="432"
                            alt={product.prodName}
                            loading={index < 4 ? "eager" : "lazy"}
                            decoding="async"
                            fetchPriority={index < 2 ? "high" : "auto"}
                            referrerPolicy="no-referrer"
                            onError={(event) => {
                              if (!event.currentTarget.dataset.retried) {
                                event.currentTarget.dataset.retried = "1";
                                event.currentTarget.removeAttribute("srcset");
                                event.currentTarget.src =
                                  "https://images.unsplash.com/photo-1541807084-5c52b6b3adef?auto=format&fit=crop&w=800&q=80";
                              } else {
                                event.currentTarget.style.display = "none";
                              }
                            }}
                          />
                        )}
                      </button>
                      <span className="product-category">{product.prodCategory}</span>
                      {product.prodQuantity <= 0 && <span className="sold-out">Sold out</span>}
                      <button
                        type="button"
                        className="quick-add"
                        onClick={() => addToCart(product)}
                        disabled={product.prodQuantity <= 0}
                        aria-label={`Add ${product.prodName} to bag`}
                      >
                        <Icon name="plus" size={18} />
                      </button>
                    </div>
                    <div className="product-info">
                      <div className="product-title-row">
                        <button
                          type="button"
                          className="product-title-trigger"
                          onClick={() => setSelectedProduct(product)}
                        >
                          <h2>{product.prodName}</h2>
                        </button>
                        <span className="product-price">{money(product.prodPrice)}</span>
                      </div>
                      <p>{product.prodDescription}</p>
                      <span className="stock-note">
                        {product.prodQuantity > 0
                          ? `${product.prodQuantity} ready to ship`
                          : "Currently unavailable"}
                      </span>
                    </div>
                  </article>
                );
              })}
            </div>
          ) : (
            <div className="state-card empty-results">
              <span className="state-icon">
                <Icon name="search" />
              </span>
              <h2>Nothing on this shelf just yet.</h2>
              <p>Try another search or browse the full collection.</p>
              <button
                type="button"
                className="button button-outline"
                onClick={() => {
                  setSearch("");
                  setCategory("Everything");
                  setSortOrder("featured");
                }}
              >
                See everything
              </button>
            </div>
          )}
        </section>
      </main>

      <footer className="site-footer">
        <div className="footer-brand">
          <span className="footer-title">catalyst shop</span>
          <span className="footer-copy">Everyday, considered. Secure INR checkout via Stripe.</span>
        </div>

        <div className="footer-links">
          <button
            type="button"
            className="footer-policy-button"
            onClick={() => setPrivacyOpen(true)}
          >
            <Icon name="shield" size={15} />
            Privacy Policy
          </button>

          <a
            className="crafted-badge"
            href="https://catalyst.zoho.com/pricing.html"
            target="_blank"
            rel="noopener noreferrer"
            aria-label="Crafted with Catalyst — Zoho Catalyst subscriptions and pricing"
          >
            <svg
              className="slate-logo"
              aria-hidden="true"
              width="16"
              height="16"
              viewBox="0 0 24 24"
              fill="none"
            >
              <path d="M12 2 21 7.2v9.6L12 22 3 16.8V7.2L12 2Z" fill="#344a3a" />
              <path d="M12 6.2 17.5 9.4 12 12.6 6.5 9.4 12 6.2Z" fill="#f6f5f0" />
              <path d="M7 12.2 12 15.1 17 12.2v2.4L12 17.5 7 14.6v-2.4Z" fill="#bd805c" />
            </svg>
            <span>Crafted with</span>
            <strong>Catalyst</strong>
          </a>
        </div>
      </footer>

      {notice && (
        <div className="toast">
          <Icon name="check" size={17} />
          {notice}
        </div>
      )}

      {/* Bag Drawer */}
      {cartOpen && (
        <div
          className="overlay"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) setCartOpen(false);
          }}
        >
          <aside className="drawer" aria-label="Shopping bag">
            <div className="drawer-header">
              <div>
                <p className="eyebrow">YOUR LITTLE COLLECTION</p>
                <h2>
                  Your bag <span>({itemCount})</span>
                </h2>
              </div>
              <button
                type="button"
                className="icon-button"
                onClick={() => setCartOpen(false)}
                aria-label="Close bag"
              >
                <Icon name="close" />
              </button>
            </div>
            {cart.length ? (
              <>
                <div className="cart-items">
                  {cart.map((item) => (
                    <div className="cart-item" key={item.productId}>
                      <div className="cart-thumb">
                        {getProductImage(item) && (
                          <img
                            src={getProductImage(item)}
                            alt=""
                            referrerPolicy="no-referrer"
                            onError={(event) => {
                              if (!event.currentTarget.dataset.retried) {
                                event.currentTarget.dataset.retried = "1";
                                event.currentTarget.src =
                                  "https://images.unsplash.com/photo-1541807084-5c52b6b3adef?auto=format&fit=crop&w=800&q=80";
                              } else {
                                event.currentTarget.style.display = "none";
                              }
                            }}
                          />
                        )}
                      </div>
                      <div className="cart-item-content">
                        <div className="cart-item-top">
                          <h3>{item.prodName}</h3>
                          <span>{money(item.prodPrice * item.quantity)}</span>
                        </div>
                        <p>{money(item.prodPrice)} each</p>
                        <div className="cart-item-bottom">
                          <div className="quantity-control">
                            <button
                              type="button"
                              onClick={() => changeQuantity(item.productId, -1)}
                              aria-label={`Remove one ${item.prodName}`}
                            >
                              <Icon name="minus" size={14} />
                            </button>
                            <span>{item.quantity}</span>
                            <button
                              type="button"
                              onClick={() => changeQuantity(item.productId, 1)}
                              aria-label={`Add one ${item.prodName}`}
                              disabled={item.quantity >= item.prodQuantity}
                            >
                              <Icon name="plus" size={14} />
                            </button>
                          </div>
                          <button
                            type="button"
                            className="remove-link"
                            onClick={() => removeFromCart(item.productId)}
                          >
                            Remove
                          </button>
                        </div>
                      </div>
                    </div>
                  ))}
                </div>
                <div className="drawer-bottom">
                  <div className="subtotal-row">
                    <span>Subtotal</span>
                    <strong>{money(cartTotal)}</strong>
                  </div>
                  <p>Shipping and any applicable taxes are calculated at checkout.</p>
                  <button
                    type="button"
                    className="button button-dark checkout-button"
                    onClick={openCheckout}
                  >
                    Continue to checkout <Icon name="arrow" size={17} />
                  </button>
                  <span className="secure-note">
                    <Icon name="leaf" size={15} /> A considered choice, delivered with care.
                  </span>
                </div>
              </>
            ) : (
              <div className="empty-bag">
                <span className="empty-bag-icon">
                  <Icon name="bag" size={28} />
                </span>
                <h3>A little room for something good.</h3>
                <p>Your bag is taking a well-earned breather.</p>
                <button
                  type="button"
                  className="button button-dark"
                  onClick={() => {
                    setCartOpen(false);
                    document.getElementById("shop")?.scrollIntoView({ behavior: "smooth" });
                  }}
                >
                  Explore the collection
                </button>
              </div>
            )}
          </aside>
        </div>
      )}

      {/* Guest Checkout Modal */}
      {checkoutOpen && (
        <div
          className="overlay modal-overlay"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget && !checkoutBusy) setCheckoutOpen(false);
          }}
        >
          <section className="checkout-modal" aria-labelledby="checkout-title">
            <div className="drawer-header">
              <div>
                <p className="eyebrow">ONE LAST THING</p>
                <h2 id="checkout-title">Let’s make it yours.</h2>
              </div>
              <button
                type="button"
                className="icon-button"
                onClick={() => setCheckoutOpen(false)}
                disabled={checkoutBusy}
                aria-label="Close checkout"
              >
                <Icon name="close" />
              </button>
            </div>
            <p className="checkout-intro">
              Enter your contact and delivery details to proceed to secure payment.
            </p>

            <form className="checkout-form" onSubmit={placeOrder} noValidate>
              <label className="form-field">
                <span>Full name</span>
                <input
                  required
                  placeholder="Your full name"
                  value={checkoutName}
                  onChange={(e) => {
                    const val = e.target.value;
                    setCheckoutName(val);
                    if (/\d/.test(val)) {
                      setCheckoutError("Numbers are not allowed in the name field.");
                    } else if (checkoutError) {
                      setCheckoutError("");
                    }
                  }}
                  autoComplete="name"
                  pattern="^[a-zA-Z\s.'-]+$"
                  title="Name cannot contain numbers"
                  className={
                    checkoutName && (/\d/.test(checkoutName) || !isValidName(checkoutName))
                      ? "input-error"
                      : ""
                  }
                />
                {checkoutName && /\d/.test(checkoutName) && (
                  <span className="field-hint error-hint">
                    Numbers are not allowed in the name field
                  </span>
                )}
              </label>

              <label className="form-field">
                <span>Email address</span>
                <input
                  type="email"
                  required
                  placeholder="you@example.com"
                  value={checkoutEmail}
                  onChange={(e) => {
                    setCheckoutEmail(e.target.value);
                    if (checkoutError) setCheckoutError("");
                  }}
                  autoComplete="email"
                  pattern="^[a-zA-Z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(?:\.[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)+$"
                  title="Please enter a valid email address (e.g. name@example.com)"
                  className={checkoutEmail && !isValidEmail(checkoutEmail) ? "input-error" : ""}
                />
                {checkoutEmail && !isValidEmail(checkoutEmail) && (
                  <span className="field-hint error-hint">
                    Must be in email format: name@example.com
                  </span>
                )}
              </label>

              <label className="form-field full-field">
                <span>Delivery address</span>
                <input
                  required
                  placeholder="Street address, City, Postal Code"
                  value={checkoutAddress}
                  onChange={(e) => {
                    setCheckoutAddress(e.target.value);
                    if (checkoutError) setCheckoutError("");
                  }}
                  autoComplete="street-address"
                />
              </label>

              <label className="form-field full-field">
                <span>Contact phone (10 digits)</span>
                <input
                  type="tel"
                  required
                  maxLength={10}
                  placeholder="10-digit mobile number"
                  value={checkoutPhone}
                  onChange={(e) => {
                    const raw = e.target.value;
                    if (/\D/.test(raw)) {
                      setCheckoutError(
                        "Phone number cannot contain letters or strings. Only numbers are allowed.",
                      );
                    } else if (checkoutError) {
                      setCheckoutError("");
                    }
                    setCheckoutPhone(raw.replace(/\D/g, "").slice(0, 10));
                  }}
                  autoComplete="tel"
                  pattern="[0-9]{10}"
                  className={checkoutPhone && checkoutPhone.length !== 10 ? "input-error" : ""}
                />
                {checkoutPhone && checkoutPhone.length > 0 && checkoutPhone.length < 10 && (
                  <span className="field-hint error-hint">
                    Must be 10 digits ({checkoutPhone.length}/10 entered)
                  </span>
                )}
                {checkoutPhone && checkoutPhone.length === 10 && (
                  <span className="field-hint success-hint">✓ 10 digits entered</span>
                )}
              </label>

              {checkoutError && (
                <p className="checkout-error" role="alert">
                  {checkoutError}
                </p>
              )}

              <div className="checkout-total">
                <span>
                  {itemCount} {itemCount === 1 ? "item" : "items"}
                </span>
                <strong>{money(cartTotal)}</strong>
              </div>

              <button
                className="button button-dark checkout-button"
                type="submit"
                disabled={checkoutBusy}
              >
                {checkoutBusy ? (
                  <>
                    <span className="button-loader" /> Preparing secure checkout…
                  </>
                ) : (
                  <>
                    Continue to secure payment <Icon name="arrow" size={17} />
                  </>
                )}
              </button>
              <p className="checkout-disclaimer">
                Your payment is processed securely by Stripe. Your details are only used to fulfil
                your order.
              </p>
            </form>
          </section>
        </div>
      )}

      {/* Product Quick-View Modal */}
      {selectedProduct && (
        <div
          className="overlay modal-overlay"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) setSelectedProduct(null);
          }}
        >
          <section
            className="product-detail-modal"
            role="dialog"
            aria-modal="true"
            aria-labelledby="product-detail-title"
          >
            <div className="drawer-header">
              <div>
                <p className="eyebrow">{selectedProduct.prodCategory || "COLLECTION"}</p>
                <h2 id="product-detail-title">{selectedProduct.prodName}</h2>
              </div>
              <button
                type="button"
                className="icon-button"
                onClick={() => setSelectedProduct(null)}
                aria-label="Close product details"
              >
                <Icon name="close" />
              </button>
            </div>
            <div className="product-detail-body">
              <div className="product-detail-image">
                {getProductImage(selectedProduct) && (
                  <img
                    src={getProductImage(selectedProduct)}
                    alt={selectedProduct.prodName}
                    referrerPolicy="no-referrer"
                  />
                )}
              </div>
              <div className="product-detail-copy">
                <p className="product-detail-price">{money(selectedProduct.prodPrice)}</p>
                <p className="product-detail-description">{selectedProduct.prodDescription}</p>
                <p className="product-detail-stock">
                  {selectedProduct.prodQuantity > 0
                    ? `${selectedProduct.prodQuantity} in stock — ships via standard delivery`
                    : "Currently unavailable"}
                </p>
                <button
                  type="button"
                  className="button button-dark checkout-button"
                  disabled={selectedProduct.prodQuantity <= 0}
                  onClick={() => {
                    addToCart(selectedProduct);
                    setSelectedProduct(null);
                  }}
                >
                  {selectedProduct.prodQuantity > 0 ? (
                    <>
                      Add to bag <Icon name="plus" size={17} />
                    </>
                  ) : (
                    "Sold out"
                  )}
                </button>
              </div>
            </div>
          </section>
        </div>
      )}

      {/* Privacy Policy Modal */}
      {privacyOpen && <PrivacyPolicyModal Icon={Icon} onClose={() => setPrivacyOpen(false)} />}
    </div>
  );
}

export default App;
