import { useEffect, useMemo, useState } from "react";
import { apiRequest } from "./api.js";
import {
  addItemToCart,
  getProductImage,
  getSavedCart,
  getSavedCheckoutDetails,
  isValidEmail,
  isValidName,
  processCheckoutReturn,
  resolveCheckoutCustomer as resolveCheckoutCustomerRequest,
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

function App() {
  const initialCheckout = useMemo(() => getSavedCheckoutDetails(), []);
  const [products, setProducts] = useState([]);
  const [cart, setCart] = useState(getSavedCart);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState("");
  const [search, setSearch] = useState("");
  const [category, setCategory] = useState("Everything");
  const [cartOpen, setCartOpen] = useState(false);
  const [checkoutOpen, setCheckoutOpen] = useState(false);
  const [checkoutBusy, setCheckoutBusy] = useState(false);
  const [notice, setNotice] = useState("");
  const [checkoutError, setCheckoutError] = useState("");
  const [checkoutName, setCheckoutName] = useState(initialCheckout.customerName);
  const [checkoutEmail, setCheckoutEmail] = useState(initialCheckout.email);
  const [checkoutAddress, setCheckoutAddress] = useState(initialCheckout.address);
  const [checkoutPhone, setCheckoutPhone] = useState(initialCheckout.phone);

  async function loadProducts({ showSpinner = true } = {}) {
    try {
      if (showSpinner) {
        setLoading(true);
      }
      const items = await apiRequest("/api/products");
      const list = Array.isArray(items) ? items : [];
      const hydrated = list.map((item) => ({
        ...item,
        prodImage: getProductImage(item),
      }));
      setProducts(hydrated);
      setLoadError("");
      return hydrated;
    } catch (error) {
      setLoadError(error.message);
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
    let active = true;

    async function initializeStorefront() {
      await Promise.resolve();
      if (!active) return;

      void loadProducts({ showSpinner: false });

      void processCheckoutReturn({
        search: window.location.search,
        pathname: window.location.pathname,
        storage: window.localStorage,
        history: window.history,
        requestFn: apiRequest,
        onCartCleared: () => setCart([]),
        onProductsReload: () => loadProducts({ showSpinner: false }),
        onNotice: (message, durationMs) => {
          setNotice(message);
          if (durationMs > 0) {
            setTimeout(() => setNotice(""), durationMs);
          }
        },
      });
    }

    void initializeStorefront();
    return () => {
      active = false;
    };
  }, []);

  // Sync cart to local storage for quick reload
  useEffect(() => {
    window.localStorage.setItem("catalyst-shop-cart", JSON.stringify(cart));
  }, [cart]);

  const categories = useMemo(
    () => [
      "Everything",
      ...new Set(products.map((product) => product.prodCategory).filter(Boolean)),
    ],
    [products],
  );

  const visibleProducts = useMemo(() => {
    const query = search.trim().toLowerCase();
    return products.filter((product) => {
      const matchesCategory = category === "Everything" || product.prodCategory === category;
      const matchesSearch =
        !query ||
        [product.prodName, product.prodDescription, product.prodCategory]
          .filter(Boolean)
          .some((value) => value.toLowerCase().includes(query));
      return product.active !== false && matchesCategory && matchesSearch;
    });
  }, [products, search, category]);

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
      <div className="announcement">
        <Icon name="leaf" size={15} />
        <span>Small things, made to make every day better.</span>
        <span className="announcement-extra">Thoughtfully chosen. Made to last.</span>
      </div>

      <header className="site-header">
        <a className="wordmark" href="#" aria-label="Catalyst Shop home">
          <span className="wordmark-symbol">
            c<span>.</span>
          </span>
          <span className="wordmark-copy">
            catalyst shop<small>EVERYDAY, CONSIDERED</small>
          </span>
        </a>
        <nav className="main-nav" aria-label="Main navigation">
          <a href="#shop">Shop all</a>
          <a href="#our-way">Our way</a>
          <a href="#footer">Journal</a>
        </nav>

        <div className="header-actions">
          <button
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

      <main>
        <section className="hero">
          <div className="hero-copy">
            <p className="eyebrow">
              <span className="eyebrow-line" /> A LITTLE MORE INTENTIONAL
            </p>
            <h1>
              Make room
              <br />
              for <em>the good</em>
              <br />
              things.
            </h1>
            <p className="hero-description">
              Everyday essentials with a softer footprint and a little more thought behind them.
            </p>
            <a className="button button-dark hero-cta" href="#shop">
              Find your favorites <Icon name="arrow" size={17} />
            </a>
            <div className="hero-note">
              <span className="hero-note-mark">
                <Icon name="leaf" size={18} />
              </span>
              <span>
                Fewer, better things.
                <br />
                <strong>That’s the whole idea.</strong>
              </span>
            </div>
          </div>
          <div className="hero-art" aria-label="A thoughtfully composed still life">
            <div className="art-sun" />
            <div className="art-vase art-vase-back">
              <span />
            </div>
            <div className="art-vase art-vase-front">
              <span />
            </div>
            <div className="art-book art-book-one" />
            <div className="art-book art-book-two" />
            <div className="art-stem stem-one">
              <i />
              <i />
              <i />
            </div>
            <div className="art-stem stem-two">
              <i />
              <i />
            </div>
            <div className="art-caption">
              OBJECTS FOR SLOWER MORNINGS <span>01 / 04</span>
            </div>
          </div>
          <div className="hero-index">EST. WITH INTENTION&nbsp; — &nbsp;VOL. 01</div>
        </section>

        <section className="values-strip" id="our-way">
          <span>GOOD THINGS, WELL MADE</span>
          <span className="value-divider">✳</span>
          <span>LESS, BUT LOVELIER</span>
          <span className="value-divider">✳</span>
          <span>MADE FOR THE EVERYDAY</span>
        </section>

        <section className="shop-section" id="shop">
          <div className="shop-heading">
            <div>
              <p className="eyebrow">THE CONSIDERED COLLECTION</p>
              <h2>
                Find your <em>everyday.</em>
              </h2>
            </div>
            <div className="shop-heading-right">
              <span className="product-total">
                {visibleProducts.length} thoughtfully chosen things
              </span>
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
                key={item}
                className={`category-chip${category === item ? " selected" : ""}`}
                onClick={() => setCategory(item)}
              >
                {item}
              </button>
            ))}
          </div>

          {loading ? (
            <div className="state-card">
              <span className="loader" /> Gathering the good things…
            </div>
          ) : loadError ? (
            <div className="state-card error-card">
              <span className="state-icon">!</span>
              <h3>We couldn’t reach the shop.</h3>
              <p>{loadError}</p>
              <button className="button button-outline" onClick={() => window.location.reload()}>
                Try again
              </button>
            </div>
          ) : visibleProducts.length ? (
            <div className="product-grid">
              {visibleProducts.map((product, index) => (
                <article className="product-card" key={product.productId}>
                  <div className={`product-image image-tone-${index % 4}`}>
                    {getProductImage(product) && (
                      <img
                        src={getProductImage(product)}
                        alt={product.prodName}
                        loading="lazy"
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
                    <span className="product-category">{product.prodCategory}</span>
                    {product.prodQuantity <= 0 && <span className="sold-out">Sold out</span>}
                    <button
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
                      <h3>{product.prodName}</h3>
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
              ))}
            </div>
          ) : (
            <div className="state-card empty-results">
              <span className="state-icon">
                <Icon name="search" />
              </span>
              <h3>Nothing on this shelf just yet.</h3>
              <p>Try another search or browse the full collection.</p>
              <button
                className="button button-outline"
                onClick={() => {
                  setSearch("");
                  setCategory("Everything");
                }}
              >
                See everything
              </button>
            </div>
          )}
        </section>

        <section className="closing-note">
          <span className="closing-flower">✳</span>
          <p>
            Keep what you love.
            <br />
            <em>Choose what lasts.</em>
          </p>
          <span className="closing-caption">A SMALLER, MORE THOUGHTFUL WAY TO SHOP</span>
        </section>
      </main>

      <footer className="site-footer" id="footer">
        <a className="wordmark footer-wordmark" href="#">
          <span className="wordmark-symbol">
            c<span>.</span>
          </span>
          <span className="wordmark-copy">
            catalyst shop<small>EVERYDAY, CONSIDERED</small>
          </span>
        </a>
        <span>Thoughtful finds for the everyday.</span>
        <span className="footer-copy">© {new Date().getFullYear()} Catalyst Shop</span>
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
                              onClick={() => changeQuantity(item.productId, -1)}
                              aria-label={`Remove one ${item.prodName}`}
                            >
                              <Icon name="minus" size={14} />
                            </button>
                            <span>{item.quantity}</span>
                            <button
                              onClick={() => changeQuantity(item.productId, 1)}
                              aria-label={`Add one ${item.prodName}`}
                              disabled={item.quantity >= item.prodQuantity}
                            >
                              <Icon name="plus" size={14} />
                            </button>
                          </div>
                          <button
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
                  <button className="button button-dark checkout-button" onClick={openCheckout}>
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
                  <span className="field-hint" style={{ color: "#36683e" }}>
                    ✓ 10 digits entered
                  </span>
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
    </div>
  );
}

export default App;
