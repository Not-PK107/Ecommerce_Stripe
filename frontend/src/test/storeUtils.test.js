import { expect, test } from "vitest";
import {
  addItemToCart,
  FALLBACK_PRODUCT_IMAGE,
  getCachedProducts,
  getProductImage,
  getSavedCart,
  getSavedCheckoutDetails,
  getUnsplashSrcSet,
  handleProductImageError,
  hydrateProducts,
  isValidEmail,
  isValidName,
  isValidPhone,
  processCheckoutReturn,
  resolveCheckoutCustomer,
  saveCachedProducts,
  syncCustomerCart,
  updateCartItemQuantity,
} from "../storeUtils.js";

function createMemoryStorage(initial = {}) {
  const map = new Map(Object.entries(initial));
  return {
    getItem(key) {
      return map.has(key) ? map.get(key) : null;
    },
    setItem(key, value) {
      map.set(key, String(value));
    },
    removeItem(key) {
      map.delete(key);
    },
  };
}

test("validation helpers validate email, name, and 10-digit phone", () => {
  expect(isValidEmail("Person@Example.com ")).toBe(true);
  expect(isValidEmail("bad-email")).toBe(false);
  expect(isValidEmail(null)).toBe(false);

  expect(isValidName("O'Connor-Smith Jr.")).toBe(true);
  expect(isValidName("User 123")).toBe(false);
  expect(isValidName("A")).toBe(false);

  expect(isValidPhone("9876543210")).toBe(true);
  expect(isValidPhone("98765")).toBe(false);
  expect(isValidPhone("98765abcde")).toBe(false);
});

test("getProductImage prioritizes backend prodImage, then name heuristics, then inline fallback", () => {
  expect(
    getProductImage({
      productId: "89157000000053001",
      prodName: "Samsung S24 Ultra",
      prodImage:
        "https://image-stripe-development.zohostratus.in/products/89157000000053001/abc.jpg",
    }),
  ).toBe("https://image-stripe-development.zohostratus.in/products/89157000000053001/abc.jpg");
  expect(
    getProductImage({
      productId: "999",
      prodName: "Custom",
      prodImage: "https://example.com/custom.jpg",
    }),
  ).toBe("https://example.com/custom.jpg");
  expect(
    getProductImage({
      productId: "999",
      prodName: "Apple MacBook Air",
      prodImage: "https://www.google.com/search?q=mac",
    }),
  ).toContain("1611186871348");
  expect(getProductImage({ productId: "999", prodName: "Ceramic Mug" })).toBe(
    FALLBACK_PRODUCT_IMAGE,
  );
  expect(getProductImage({ productId: "999", prodName: "16GB RAM Module" })).toContain(
    "1562976540",
  );
});

test("handleProductImageError swaps src to inline fallback and clears srcset", () => {
  const attrs = new Map([["srcset", "https://example.com/a.jpg 400w"]]);
  const img = {
    src: "https://example.com/broken.jpg",
    dataset: {},
    removeAttribute(name) {
      attrs.delete(name);
    },
  };
  handleProductImageError({ currentTarget: img });
  expect(img.src).toBe(FALLBACK_PRODUCT_IMAGE);
  expect(img.dataset.fallbackApplied).toBe("1");
  expect(attrs.has("srcset")).toBe(false);
});

test("getSavedCart and getSavedCheckoutDetails safely handle corrupted or invalid storage", () => {
  const corrupted = createMemoryStorage({
    "catalyst-shop-cart": "{not-json",
    "catalyst-shop-checkout-details": "{bad",
  });
  expect(getSavedCart(corrupted)).toEqual([]);
  expect(getSavedCheckoutDetails(corrupted)).toEqual({
    customerName: "",
    email: "",
    phone: "",
    address: "",
  });

  const filtered = createMemoryStorage({
    "catalyst-shop-cart": JSON.stringify([
      { productId: "p-1", quantity: 2 },
      { productId: "p-2", quantity: 0 },
      { productId: 123, quantity: 1 },
      null,
    ]),
  });
  expect(getSavedCart(filtered)).toEqual([{ productId: "p-1", quantity: 2 }]);
});

test("addItemToCart and updateCartItemQuantity enforce stock bounds and removal", () => {
  const product = { productId: "p-1", prodName: "Mouse", prodQuantity: 2 };

  const first = addItemToCart([], product);
  expect(first.status).toBe("added");
  expect(first.cart[0].quantity).toBe(1);

  const second = addItemToCart(first.cart, product);
  expect(second.status).toBe("added");
  expect(second.cart[0].quantity).toBe(2);

  const limit = addItemToCart(second.cart, product);
  expect(limit.status).toBe("stock_limit");
  expect(limit.cart[0].quantity).toBe(2);

  const outOfStock = addItemToCart([], { ...product, prodQuantity: 0 });
  expect(outOfStock.status).toBe("out_of_stock");

  const clamped = updateCartItemQuantity(second.cart, [product], "p-1", 5);
  expect(clamped[0].quantity).toBe(2);

  const removed = updateCartItemQuantity(second.cart, [product], "p-1", -2);
  expect(removed).toEqual([]);
});

test("syncCustomerCart deletes stale server items, updates existing, and posts new items", async () => {
  const requests = [];
  const requestFn = async (url, options = { method: "GET" }) => {
    const method = options.method || "GET";
    requests.push({ url, method, body: options.body });
    if (url === "/api/cart/cust-1" && method === "GET") {
      return {
        items: {
          "stale-1": { productId: "stale-1", quantity: 1 },
          "p-1": { productId: "p-1", quantity: 1 },
        },
      };
    }
    return {};
  };

  await syncCustomerCart(
    "cust-1",
    [
      { productId: "p-1", quantity: 3 },
      { productId: "p-2", quantity: 2 },
    ],
    requestFn,
  );

  expect(requests.map((r) => `${r.method} ${r.url}`)).toEqual([
    "GET /api/cart/cust-1",
    "DELETE /api/cart/cust-1/items/stale-1",
    "PUT /api/cart/cust-1/items/p-1",
    "POST /api/cart/cust-1/items",
  ]);
});

test("resolveCheckoutCustomer falls back to login + update only on 409 Conflict", async () => {
  const calls = [];
  const details = {
    customerName: "Alice",
    email: "alice@example.com",
    phone: "9876543210",
    address: "1 Rd",
  };
  const resolved = await resolveCheckoutCustomer(details, async (url, opts) => {
    calls.push(`${opts.method} ${url}`);
    if (url === "/api/customers") {
      const err = new Error("Conflict");
      err.status = 409;
      throw err;
    }
    if (url === "/api/customers/login") {
      return { customerId: "cust-42" };
    }
    return { customerId: "cust-42", ...details };
  });

  expect(resolved.customerId).toBe("cust-42");
  expect(calls).toEqual([
    "POST /api/customers",
    "POST /api/customers/login",
    "PUT /api/customers/cust-42",
  ]);

  await expect(
    resolveCheckoutCustomer(details, async () => {
      const err = new Error("Bad Request");
      err.status = 400;
      throw err;
    }),
  ).rejects.toMatchObject({ status: 400 });
});

test("processCheckoutReturn clears state on success, keeps pending order on failure, and clears on cancel", async () => {
  const storageFail = createMemoryStorage({
    "catalyst-shop-cart": JSON.stringify([{ productId: "p-1", quantity: 1 }]),
    "catalyst-shop-pending-order": "ord-1",
  });
  let replaceCalled = false;
  let clearedCart = false;
  const notices = [];

  const failOutcome = await processCheckoutReturn({
    search: "?checkout=success&orderId=ord-1",
    pathname: "/",
    storage: storageFail,
    history: {
      replaceState: () => {
        replaceCalled = true;
      },
    },
    requestFn: async () => {
      throw new Error("Temporary error");
    },
    onCartCleared: () => {
      clearedCart = true;
    },
    onProductsReload: async () => {},
    onNotice: (msg) => notices.push(msg),
  });
  expect(failOutcome).toBe("failed");
  expect(replaceCalled).toBe(false);
  expect(clearedCart).toBe(false);
  expect(storageFail.getItem("catalyst-shop-pending-order")).toBe("ord-1");

  const storageOk = createMemoryStorage({
    "catalyst-shop-cart": JSON.stringify([{ productId: "p-1", quantity: 1 }]),
    "catalyst-shop-pending-order": "ord-1",
  });
  let okReplaced = false;
  let okCleared = false;
  const okOutcome = await processCheckoutReturn({
    search: "?checkout=success&orderId=ord-1",
    pathname: "/",
    storage: storageOk,
    history: {
      replaceState: () => {
        okReplaced = true;
      },
    },
    requestFn: async () => ({ orderId: "ord-1", orderStatus: "PAID" }),
    onCartCleared: () => {
      okCleared = true;
    },
    onProductsReload: async () => {},
    onNotice: (msg) => notices.push(msg),
  });
  expect(okOutcome).toBe("confirmed");
  expect(okReplaced).toBe(true);
  expect(okCleared).toBe(true);
  expect(storageOk.getItem("catalyst-shop-pending-order")).toBeNull();
  expect(storageOk.getItem("catalyst-shop-cart")).toBeNull();

  const storageCancel = createMemoryStorage({ "catalyst-shop-pending-order": "ord-2" });
  let cancelReplaced = false;
  const cancelOutcome = await processCheckoutReturn({
    search: "?checkout=cancelled",
    pathname: "/",
    storage: storageCancel,
    history: {
      replaceState: () => {
        cancelReplaced = true;
      },
    },
    requestFn: async () => ({}),
    onCartCleared: () => {},
    onProductsReload: async () => {},
    onNotice: (msg) => notices.push(msg),
  });
  expect(cancelOutcome).toBe("cancelled");
  expect(cancelReplaced).toBe(true);
  expect(storageCancel.getItem("catalyst-shop-pending-order")).toBeNull();
});

test("saveCachedProducts and getCachedProducts enforce TTL and handle corrupted payloads", () => {
  const storage = createMemoryStorage();
  saveCachedProducts(
    [{ productId: "p-1", prodName: "Desk Lamp", prodPrice: 2500, prodQuantity: 2 }],
    storage,
    1000,
  );

  expect(getCachedProducts(storage, 2000, 5000)).toHaveLength(1);
  expect(getCachedProducts(storage, 7000, 5000)).toEqual([]);

  const corrupted = createMemoryStorage({ "catalyst-shop-products-cache": "{bad-json" });
  expect(getCachedProducts(corrupted, 2000, 5000)).toEqual([]);
});

test("getUnsplashSrcSet builds responsive srcSet only for Unsplash URLs", () => {
  const srcSet = getUnsplashSrcSet(
    "https://images.unsplash.com/photo-1610945265064-0e34e5519bbf?auto=format&fit=crop&w=800&q=80",
  );
  expect(srcSet).toContain("w=400");
  expect(srcSet).toContain("400w");
  expect(srcSet).toContain("800w");
  expect(getUnsplashSrcSet("https://example.com/lamp.jpg")).toBeUndefined();
  expect(
    hydrateProducts([{ productId: "p-1", prodName: "16GB RAM Module" }])[0].prodImage,
  ).toContain("1562976540");
  expect(hydrateProducts(null)).toEqual([]);
});
