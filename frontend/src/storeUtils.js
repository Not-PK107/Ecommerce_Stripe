const MACBOOK_IMAGE =
  "https://images.unsplash.com/photo-1611186871348-b1ce696e52c9?auto=format&fit=crop&w=800&q=80";
const SAMSUNG_IMAGE =
  "https://images.unsplash.com/photo-1610945265064-0e34e5519bbf?auto=format&fit=crop&w=800&q=80";
const RAM_IMAGE =
  "https://images.unsplash.com/photo-1562976540-1502c2145186?auto=format&fit=crop&w=800&q=80";
const IPHONE_IMAGE =
  "https://images.unsplash.com/photo-1695048133142-1a20484d2569?auto=format&fit=crop&w=800&q=80";

export const FALLBACK_PRODUCT_IMAGE =
  "data:image/svg+xml;charset=UTF-8," +
  encodeURIComponent(
    '<svg xmlns="http://www.w3.org/2000/svg" width="400" height="432" viewBox="0 0 400 432">' +
      '<rect width="400" height="432" fill="#f3f4f6"/>' +
      '<rect x="130" y="136" width="140" height="120" rx="14" fill="#e5e7eb" stroke="#9ca3af" stroke-width="4"/>' +
      '<circle cx="170" cy="176" r="14" fill="#9ca3af"/>' +
      '<path d="M142 238l38-42 28 30 22-22 28 34z" fill="#9ca3af"/>' +
      '<text x="200" y="294" text-anchor="middle" font-family="system-ui,sans-serif" font-size="16" fill="#6b7280">Image unavailable</text>' +
      "</svg>",
  );

export function getProductImage(product) {
  const name = (product?.prodName || "").toLowerCase();
  const rawImage = typeof product?.prodImage === "string" ? product.prodImage.trim() : "";

  if (
    rawImage &&
    (rawImage.startsWith("http") || rawImage.startsWith("data:image/")) &&
    !rawImage.includes("google.com/search")
  ) {
    return rawImage;
  }

  if (name.includes("iphone") || name.includes("16 pro") || name.includes("16 pro max")) {
    return IPHONE_IMAGE;
  }

  if (
    (name.includes("macbook") ||
      name.includes("m1") ||
      name.includes("apple") ||
      name.includes("mac") ||
      name.includes("laptop")) &&
    !name.includes("iphone")
  ) {
    return MACBOOK_IMAGE;
  }

  if (
    name.includes("s24") ||
    name.includes("samsung") ||
    name.includes("galaxy") ||
    name.includes("ultra")
  ) {
    return SAMSUNG_IMAGE;
  }

  if (
    /\bram\b/.test(name) ||
    name.includes("ddr4") ||
    /\bddr\b/.test(name) ||
    name.includes("memory")
  ) {
    return RAM_IMAGE;
  }

  return FALLBACK_PRODUCT_IMAGE;
}

export function handleProductImageError(event) {
  const img = event?.currentTarget;
  if (!img || img.dataset.fallbackApplied) return;
  img.dataset.fallbackApplied = "1";
  img.removeAttribute("srcset");
  img.src = FALLBACK_PRODUCT_IMAGE;
}

export function getUnsplashSrcSet(imageUrl) {
  if (!imageUrl || typeof imageUrl !== "string") return undefined;
  try {
    const parsed = new URL(imageUrl);
    if (parsed.hostname !== "images.unsplash.com") return undefined;
    const widths = [400, 800];
    return widths
      .map((width) => {
        const next = new URL(parsed.toString());
        next.searchParams.set("w", String(width));
        next.searchParams.set("auto", "format");
        next.searchParams.set("fit", "crop");
        next.searchParams.set("q", width <= 400 ? "75" : "80");
        return `${next.toString()} ${width}w`;
      })
      .join(", ");
  } catch {
    return undefined;
  }
}

export function isValidEmail(email) {
  if (!email || typeof email !== "string") return false;
  const emailRegex =
    /^[a-zA-Z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(?:\.[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)+$/;
  return emailRegex.test(email.trim());
}

export function isValidName(name) {
  if (!name || typeof name !== "string") return false;
  const trimmed = name.trim();
  return trimmed.length >= 2 && !/\d/.test(trimmed) && /^[a-zA-Z\s.'-]+$/.test(trimmed);
}

export function isValidPhone(phone) {
  if (!phone || typeof phone !== "string") return false;
  return /^\d{10}$/.test(phone.trim());
}

export const PRODUCTS_CACHE_KEY = "catalyst-shop-products-cache";
export const PRODUCTS_CACHE_TTL_MS = 5 * 60 * 1000;

export function hydrateProducts(items) {
  if (!Array.isArray(items)) return [];
  return items
    .filter((item) => item && typeof item === "object" && typeof item.productId === "string")
    .map((item) => ({
      ...item,
      prodImage: getProductImage(item),
    }));
}

export function getCachedProducts(
  storage = globalThis.window?.localStorage,
  now = Date.now(),
  ttlMs = PRODUCTS_CACHE_TTL_MS,
) {
  try {
    const raw = JSON.parse(storage?.getItem(PRODUCTS_CACHE_KEY) || "null");
    if (!raw || typeof raw !== "object" || !Array.isArray(raw.items)) {
      return [];
    }
    if (typeof raw.timestamp !== "number" || now - raw.timestamp > ttlMs) {
      return [];
    }
    return hydrateProducts(raw.items);
  } catch {
    return [];
  }
}

export function saveCachedProducts(
  items,
  storage = globalThis.window?.localStorage,
  now = Date.now(),
) {
  try {
    if (!Array.isArray(items)) return;
    storage?.setItem(PRODUCTS_CACHE_KEY, JSON.stringify({ timestamp: now, items }));
  } catch {
    // Ignore storage quota or serialization errors.
  }
}

export function getSavedCart(storage = globalThis.window?.localStorage) {
  try {
    const saved = JSON.parse(storage?.getItem("catalyst-shop-cart") || "[]");
    return Array.isArray(saved)
      ? saved.filter(
          (item) =>
            item &&
            typeof item.productId === "string" &&
            Number.isInteger(item.quantity) &&
            item.quantity > 0,
        )
      : [];
  } catch {
    return [];
  }
}

export function getSavedCheckoutDetails(storage = globalThis.window?.localStorage) {
  try {
    const saved = JSON.parse(storage?.getItem("catalyst-shop-checkout-details") || "null");
    if (!saved || typeof saved !== "object") {
      return { customerName: "", email: "", phone: "", address: "" };
    }
    return {
      customerName: typeof saved.customerName === "string" ? saved.customerName : "",
      email: typeof saved.email === "string" ? saved.email : "",
      phone: typeof saved.phone === "string" ? saved.phone : "",
      address: typeof saved.address === "string" ? saved.address : "",
    };
  } catch {
    return { customerName: "", email: "", phone: "", address: "" };
  }
}

export function addItemToCart(currentCart, product) {
  if (!product || product.prodQuantity <= 0) {
    return { cart: currentCart, status: "out_of_stock" };
  }
  const existing = currentCart.find((item) => item.productId === product.productId);
  if (existing && existing.quantity >= product.prodQuantity) {
    return { cart: currentCart, status: "stock_limit" };
  }

  const nextCart = existing
    ? currentCart.map((item) =>
        item.productId === product.productId ? { ...item, quantity: item.quantity + 1 } : item,
      )
    : [...currentCart, { ...product, prodImage: getProductImage(product), quantity: 1 }];
  return { cart: nextCart, status: "added" };
}

export function updateCartItemQuantity(currentCart, products, productId, amount) {
  const item = currentCart.find((entry) => entry.productId === productId);
  if (!item) return currentCart;

  const product = products.find((entry) => entry.productId === productId);
  const maxAllowed =
    product && typeof product.prodQuantity === "number"
      ? Math.max(0, product.prodQuantity)
      : item.quantity;
  const targetQty = Math.min(item.quantity + amount, maxAllowed);

  if (targetQty <= 0) {
    return currentCart.filter((entry) => entry.productId !== productId);
  }

  return currentCart.map((entry) =>
    entry.productId === productId ? { ...entry, quantity: targetQty } : entry,
  );
}

export async function syncCustomerCart(customerId, cart, requestFn) {
  const serverCart = await requestFn(`/api/cart/${encodeURIComponent(customerId)}`);
  const serverItems = serverCart?.items || {};
  const desiredIds = new Set(cart.map((item) => item.productId));

  await Promise.all(
    Object.keys(serverItems)
      .filter((productId) => !desiredIds.has(productId))
      .map((productId) =>
        requestFn(
          `/api/cart/${encodeURIComponent(customerId)}/items/${encodeURIComponent(productId)}`,
          { method: "DELETE" },
        ),
      ),
  );

  for (const item of cart) {
    const itemUrl = `/api/cart/${encodeURIComponent(customerId)}/items/${encodeURIComponent(item.productId)}`;
    if (serverItems[item.productId]) {
      await requestFn(itemUrl, {
        method: "PUT",
        body: JSON.stringify({ quantity: item.quantity }),
      });
    } else {
      await requestFn(`/api/cart/${encodeURIComponent(customerId)}/items`, {
        method: "POST",
        body: JSON.stringify({ productId: item.productId, quantity: item.quantity }),
      });
    }
  }
}

export async function resolveCheckoutCustomer(details, requestFn) {
  try {
    return await requestFn("/api/customers", {
      method: "POST",
      body: JSON.stringify(details),
    });
  } catch (err) {
    if (err.status !== 409) {
      throw err;
    }
    const existing = await requestFn("/api/customers/login", {
      method: "POST",
      body: JSON.stringify({ email: details.email }),
    });
    return requestFn(`/api/customers/${encodeURIComponent(existing.customerId)}`, {
      method: "PUT",
      body: JSON.stringify(details),
    });
  }
}

export async function processCheckoutReturn({
  search,
  pathname,
  storage,
  history,
  requestFn,
  onCartCleared,
  onProductsReload,
  onNotice,
}) {
  const urlParams = new URLSearchParams(search || "");
  const checkoutResult = urlParams.get("checkout");
  const orderId = urlParams.get("orderId") || storage?.getItem("catalyst-shop-pending-order");

  if (checkoutResult === "success") {
    if (!orderId) {
      history?.replaceState({}, "", pathname);
      onNotice("Missing order reference for payment confirmation.", 4500);
      return "missing_order";
    }

    onNotice("Confirming your payment…", 0);
    try {
      await requestFn(`/api/payments/confirm/${encodeURIComponent(orderId)}`, {
        method: "POST",
      });
      onCartCleared();
      storage?.removeItem("catalyst-shop-cart");
      storage?.removeItem("catalyst-shop-pending-order");
      history?.replaceState({}, "", pathname);
      await onProductsReload();
      onNotice("Payment complete — thank you for your order!", 3500);
      return "confirmed";
    } catch (err) {
      await onProductsReload();
      onNotice(err.message || "Could not confirm payment. Please try refreshing.", 5000);
      return "failed";
    }
  }

  if (checkoutResult === "cancelled") {
    onNotice("Checkout was cancelled. Your basket is still here.", 0);
    storage?.removeItem("catalyst-shop-pending-order");
    history?.replaceState({}, "", pathname);
    return "cancelled";
  }

  return "none";
}
