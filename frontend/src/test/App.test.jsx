import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, test, vi } from "vitest";
import App from "../App.jsx";
import { API_BASE_URL } from "../api.js";

const SAMPLE_PRODUCTS = [
  {
    productId: "p-1",
    prodName: "Desk Lamp",
    prodDescription: "Warm brass lamp",
    prodPrice: 2500,
    prodQuantity: 2,
    prodCategory: "Lighting",
    prodImage: "https://example.com/lamp.jpg",
    active: true,
  },
  {
    productId: "p-2",
    prodName: "Stoneware Mug",
    prodDescription: "Matte ceramic mug",
    prodPrice: 800,
    prodQuantity: 5,
    prodCategory: "Kitchen",
    prodImage: "https://example.com/mug.jpg",
    active: true,
  },
];

function jsonResponse(body, status = 200) {
  return new Response(body === null ? null : JSON.stringify(body), {
    status,
    headers: body === null ? {} : { "Content-Type": "application/json" },
  });
}

function setBrowserLocation({ search = "", pathname = "/" } = {}) {
  const assign = vi.fn();
  const replaceState = vi.spyOn(window.history, "replaceState").mockImplementation(() => {});
  Object.defineProperty(window, "location", {
    configurable: true,
    value: {
      ...window.location,
      search,
      pathname,
      assign,
    },
  });
  return { assign, replaceState };
}

function toApiPath(rawUrl) {
  const str = String(rawUrl);
  if (API_BASE_URL && str.startsWith(API_BASE_URL)) {
    return str.slice(API_BASE_URL.length);
  }
  return str;
}

function createFetchMock(handler) {
  const calls = [];
  const fetchSpy = vi.spyOn(globalThis, "fetch").mockImplementation(async (url, options = {}) => {
    const method = (options.method || "GET").toUpperCase();
    const path = toApiPath(url);
    const body = options.body ? JSON.parse(options.body) : undefined;
    calls.push({ url: path, method, body, options });
    return handler(path, method, body, calls);
  });
  return { calls, fetchSpy };
}

describe("App integration", () => {
  beforeEach(() => {
    setBrowserLocation({ search: "", pathname: "/" });
  });

  test("hydrates valid cart and checkout details from localStorage while filtering invalid entries", async () => {
    window.localStorage.setItem(
      "catalyst-shop-cart",
      JSON.stringify([
        { productId: "p-1", prodName: "Desk Lamp", prodPrice: 2500, prodQuantity: 2, quantity: 2 },
        { productId: "bad-qty", prodName: "Zero", prodPrice: 100, quantity: 0 },
        { productId: 999, prodName: "BadId", prodPrice: 100, quantity: 1 },
        null,
      ]),
    );
    window.localStorage.setItem(
      "catalyst-shop-checkout-details",
      JSON.stringify({
        customerName: "Priya Nair",
        email: "priya@example.com",
        phone: "9876543210",
        address: "42 MG Road, Bengaluru",
      }),
    );

    createFetchMock(async (url) => {
      if (url === "/api/products") return jsonResponse(SAMPLE_PRODUCTS);
      throw new Error(`Unexpected request: ${url}`);
    });

    render(<App />);

    await screen.findByText("Desk Lamp");
    expect(screen.getByRole("heading", { name: "Products" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Shop all" })).toHaveAttribute("href", "#shop");
    expect(screen.queryByText("Our way")).not.toBeInTheDocument();
    expect(screen.queryByText("Journal")).not.toBeInTheDocument();
    expect(screen.queryByText(/Make room/i)).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Open bag, 2 items" })).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Open bag, 2 items" }));
    expect(screen.getByText("Your bag")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: /Continue to checkout/i }));
    expect(screen.getByPlaceholderText("Your full name")).toHaveValue("Priya Nair");
    expect(screen.getByPlaceholderText("you@example.com")).toHaveValue("priya@example.com");
    expect(screen.getByPlaceholderText("Street address, City, Postal Code")).toHaveValue(
      "42 MG Road, Bengaluru",
    );
    expect(screen.getByPlaceholderText("10-digit mobile number")).toHaveValue("9876543210");
  });

  test("enforces product stock limits on addToCart and clamps/removes items in bag drawer", async () => {
    createFetchMock(async (url) => {
      if (url === "/api/products") return jsonResponse(SAMPLE_PRODUCTS);
      throw new Error(`Unexpected request: ${url}`);
    });

    render(<App />);
    await screen.findByText("Desk Lamp");

    const addLamp = screen.getByRole("button", { name: "Add Desk Lamp to bag" });
    fireEvent.click(addLamp);
    fireEvent.click(addLamp);
    fireEvent.click(addLamp);

    expect(
      screen.getByText("You’ve reached the available stock for this item."),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Open bag, 2 items" })).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Open bag, 2 items" }));
    const incrementBtn = screen.getByRole("button", { name: "Add one Desk Lamp" });
    expect(incrementBtn).toBeDisabled();

    const decrementBtn = screen.getByRole("button", { name: "Remove one Desk Lamp" });
    fireEvent.click(decrementBtn);
    expect(screen.getByRole("button", { name: "Open bag, 1 items" })).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Remove one Desk Lamp" }));
    expect(screen.getByText("Your bag is taking a well-earned breather.")).toBeInTheDocument();
    expect(JSON.parse(window.localStorage.getItem("catalyst-shop-cart"))).toEqual([]);
  });

  test("placeOrder resolves 409 customer conflict, diffs syncCart (DELETE/PUT/POST), creates order, and redirects to Stripe", async () => {
    const { assign } = setBrowserLocation({ search: "", pathname: "/" });

    window.localStorage.setItem(
      "catalyst-shop-cart",
      JSON.stringify([
        { productId: "p-1", prodName: "Desk Lamp", prodPrice: 2500, prodQuantity: 2, quantity: 2 },
        {
          productId: "p-2",
          prodName: "Stoneware Mug",
          prodPrice: 800,
          prodQuantity: 5,
          quantity: 1,
        },
      ]),
    );
    window.localStorage.setItem(
      "catalyst-shop-checkout-details",
      JSON.stringify({
        customerName: "Priya Nair",
        email: "priya@example.com",
        phone: "9876543210",
        address: "42 MG Road, Bengaluru",
      }),
    );

    const { calls } = createFetchMock(async (url, method) => {
      if (url === "/api/products" && method === "GET") {
        return jsonResponse(SAMPLE_PRODUCTS);
      }
      if (url === "/api/customers" && method === "POST") {
        return jsonResponse({ message: "Email already registered" }, 409);
      }
      if (url === "/api/customers/login" && method === "POST") {
        return jsonResponse({ customerId: "cust-42" });
      }
      if (url === "/api/customers/cust-42" && method === "PUT") {
        return jsonResponse({ customerId: "cust-42" });
      }
      if (url === "/api/cart/cust-42" && method === "GET") {
        return jsonResponse({
          items: {
            "stale-9": { productId: "stale-9", quantity: 1 },
            "p-1": { productId: "p-1", quantity: 1 },
          },
        });
      }
      if (url === "/api/cart/cust-42/items/stale-9" && method === "DELETE") {
        return jsonResponse(null, 204);
      }
      if (url === "/api/cart/cust-42/items/p-1" && method === "PUT") {
        return jsonResponse({});
      }
      if (url === "/api/cart/cust-42/items" && method === "POST") {
        return jsonResponse({});
      }
      if (url === "/api/orders/cust-42" && method === "POST") {
        return jsonResponse({ orderId: "ord-99" });
      }
      if (url === "/api/payments/checkout/ord-99" && method === "POST") {
        return jsonResponse({ checkoutUrl: "https://checkout.stripe.com/pay/cs_test_99" });
      }
      throw new Error(`Unexpected request: ${method} ${url}`);
    });

    render(<App />);
    await screen.findByText("Desk Lamp");

    fireEvent.click(screen.getByRole("button", { name: "Open bag, 3 items" }));
    fireEvent.click(screen.getByRole("button", { name: /Continue to checkout/i }));
    fireEvent.click(screen.getByRole("button", { name: /Continue to secure payment/i }));

    await waitFor(() => {
      expect(assign).toHaveBeenCalledWith("https://checkout.stripe.com/pay/cs_test_99");
    });

    expect(window.localStorage.getItem("catalyst-shop-pending-order")).toBe("ord-99");
    expect(calls.map((c) => `${c.method} ${c.url}`)).toEqual([
      "GET /api/products",
      "POST /api/customers",
      "POST /api/customers/login",
      "PUT /api/customers/cust-42",
      "GET /api/cart/cust-42",
      "DELETE /api/cart/cust-42/items/stale-9",
      "PUT /api/cart/cust-42/items/p-1",
      "POST /api/cart/cust-42/items",
      "POST /api/orders/cust-42",
      "POST /api/payments/checkout/ord-99",
    ]);

    const putCall = calls.find(
      (c) => c.method === "PUT" && c.url === "/api/cart/cust-42/items/p-1",
    );
    expect(putCall.body).toEqual({ quantity: 2 });
    const postCartCall = calls.find(
      (c) => c.method === "POST" && c.url === "/api/cart/cust-42/items",
    );
    expect(postCartCall.body).toEqual({ productId: "p-2", quantity: 1 });
  });

  test("placeOrder surfaces non-409 customer creation errors without calling login or order APIs", async () => {
    window.localStorage.setItem(
      "catalyst-shop-cart",
      JSON.stringify([
        { productId: "p-1", prodName: "Desk Lamp", prodPrice: 2500, prodQuantity: 2, quantity: 1 },
      ]),
    );
    window.localStorage.setItem(
      "catalyst-shop-checkout-details",
      JSON.stringify({
        customerName: "Priya Nair",
        email: "priya@example.com",
        phone: "9876543210",
        address: "42 MG Road, Bengaluru",
      }),
    );

    const { calls } = createFetchMock(async (url, method) => {
      if (url === "/api/products") return jsonResponse(SAMPLE_PRODUCTS);
      if (url === "/api/customers" && method === "POST") {
        return jsonResponse({ message: "Invalid customer payload" }, 400);
      }
      throw new Error(`Unexpected request: ${method} ${url}`);
    });

    render(<App />);
    await screen.findByText("Desk Lamp");

    fireEvent.click(screen.getByRole("button", { name: "Open bag, 1 items" }));
    fireEvent.click(screen.getByRole("button", { name: /Continue to checkout/i }));
    fireEvent.click(screen.getByRole("button", { name: /Continue to secure payment/i }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Invalid customer payload");
    expect(calls.map((c) => `${c.method} ${c.url}`)).toEqual([
      "GET /api/products",
      "POST /api/customers",
    ]);
  });

  test("handles checkout=success URL by confirming payment, clearing cart/storage, replacing URL, and reloading products", async () => {
    const { replaceState } = setBrowserLocation({
      search: "?checkout=success&orderId=ord-77",
      pathname: "/",
    });

    window.localStorage.setItem(
      "catalyst-shop-cart",
      JSON.stringify([
        { productId: "p-1", prodName: "Desk Lamp", prodPrice: 2500, prodQuantity: 2, quantity: 1 },
      ]),
    );
    window.localStorage.setItem("catalyst-shop-pending-order", "ord-77");

    const { calls } = createFetchMock(async (url, method) => {
      if (url === "/api/products" && method === "GET") return jsonResponse(SAMPLE_PRODUCTS);
      if (url === "/api/payments/confirm/ord-77" && method === "POST") {
        return jsonResponse({ orderId: "ord-77", orderStatus: "PAID" });
      }
      throw new Error(`Unexpected request: ${method} ${url}`);
    });

    render(<App />);

    expect(
      await screen.findByText("Payment complete — thank you for your order!"),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Open bag, 0 items" })).toBeInTheDocument();
    expect(window.localStorage.getItem("catalyst-shop-pending-order")).toBeNull();
    expect(JSON.parse(window.localStorage.getItem("catalyst-shop-cart"))).toEqual([]);
    expect(replaceState).toHaveBeenCalledWith({}, "", "/");
    expect(calls.filter((c) => c.url === "/api/products")).toHaveLength(2);
  });

  test("handles checkout=success with missing orderId and checkout=cancelled without losing cart", async () => {
    const { replaceState: replaceMissing } = setBrowserLocation({
      search: "?checkout=success",
      pathname: "/",
    });

    const { calls: missingCalls } = createFetchMock(async (url) => {
      if (url === "/api/products") return jsonResponse(SAMPLE_PRODUCTS);
      throw new Error(`Unexpected request: ${url}`);
    });

    const { unmount } = render(<App />);
    expect(
      await screen.findByText("Missing order reference for payment confirmation."),
    ).toBeInTheDocument();
    expect(replaceMissing).toHaveBeenCalledWith({}, "", "/");
    expect(missingCalls.some((c) => c.url.includes("/api/payments/confirm"))).toBe(false);
    unmount();

    const { replaceState: replaceCancel } = setBrowserLocation({
      search: "?checkout=cancelled",
      pathname: "/",
    });
    window.localStorage.setItem(
      "catalyst-shop-cart",
      JSON.stringify([
        {
          productId: "p-2",
          prodName: "Stoneware Mug",
          prodPrice: 800,
          prodQuantity: 5,
          quantity: 2,
        },
      ]),
    );
    window.localStorage.setItem("catalyst-shop-pending-order", "ord-88");

    render(<App />);
    expect(
      await screen.findByText("Checkout was cancelled. Your basket is still here."),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Open bag, 2 items" })).toBeInTheDocument();
    expect(window.localStorage.getItem("catalyst-shop-pending-order")).toBeNull();
    expect(replaceCancel).toHaveBeenCalledWith({}, "", "/");
  });

  test("handles checkout=success using localStorage pending order fallback and preserves cart on confirm error", async () => {
    const { replaceState } = setBrowserLocation({
      search: "?checkout=success",
      pathname: "/",
    });

    window.localStorage.setItem(
      "catalyst-shop-cart",
      JSON.stringify([
        { productId: "p-1", prodName: "Desk Lamp", prodPrice: 2500, prodQuantity: 2, quantity: 1 },
      ]),
    );
    window.localStorage.setItem("catalyst-shop-pending-order", "ord-fallback-55");

    const { calls } = createFetchMock(async (url, method) => {
      if (url === "/api/products" && method === "GET") return jsonResponse(SAMPLE_PRODUCTS);
      if (url === "/api/payments/confirm/ord-fallback-55" && method === "POST") {
        return jsonResponse({ message: "Payment has not been completed in Stripe" }, 409);
      }
      throw new Error(`Unexpected request: ${method} ${url}`);
    });

    render(<App />);

    expect(await screen.findByText("Payment has not been completed in Stripe")).toBeInTheDocument();
    expect(
      calls.some((c) => c.method === "POST" && c.url === "/api/payments/confirm/ord-fallback-55"),
    ).toBe(true);
    expect(screen.getByRole("button", { name: "Open bag, 1 items" })).toBeInTheDocument();
    expect(window.localStorage.getItem("catalyst-shop-pending-order")).toBe("ord-fallback-55");
    expect(replaceState).not.toHaveBeenCalled();
  });

  test("renders cached products immediately while refreshing in background and accepts prefetched products", async () => {
    window.localStorage.setItem(
      "catalyst-shop-products-cache",
      JSON.stringify({
        timestamp: Date.now(),
        items: [SAMPLE_PRODUCTS[0]],
      }),
    );

    const { calls } = createFetchMock(async (url) => {
      if (url === "/api/products") return jsonResponse(SAMPLE_PRODUCTS);
      throw new Error(`Unexpected request: ${url}`);
    });

    const { unmount } = render(<App />);
    expect(screen.getByText("Desk Lamp")).toBeInTheDocument();
    await screen.findByText("Stoneware Mug");
    expect(calls.filter((c) => c.url === "/api/products")).toHaveLength(1);
    unmount();

    window.localStorage.clear();
    const prefetched = Promise.resolve({ ok: true, items: SAMPLE_PRODUCTS });
    render(<App initialProductsRequest={prefetched} />);
    await screen.findByText("Desk Lamp");
    expect(calls.filter((c) => c.url === "/api/products")).toHaveLength(1);
  });

  test("supports sorting, product quick-view modal, security policy modal, and Crafted by Slate footer link", async () => {
    createFetchMock(async (url) => {
      if (url === "/api/products") return jsonResponse(SAMPLE_PRODUCTS);
      throw new Error(`Unexpected request: ${url}`);
    });

    render(<App />);
    await screen.findByText("Desk Lamp");

    // Sort price low to high -> Stoneware Mug (800) before Desk Lamp (2500)
    fireEvent.change(screen.getByLabelText("Sort products"), { target: { value: "price-asc" } });
    const titles = screen.getAllByRole("heading", { level: 2 }).map((el) => el.textContent);
    expect(titles.slice(0, 2)).toEqual(["Stoneware Mug", "Desk Lamp"]);

    // Quick-view modal
    fireEvent.click(screen.getByRole("button", { name: "View Desk Lamp details" }));
    expect(screen.getByRole("dialog")).toHaveTextContent("Warm brass lamp");
    fireEvent.click(screen.getByRole("button", { name: "Add to bag" }));
    expect(screen.getByRole("button", { name: "Open bag, 1 items" })).toBeInTheDocument();

    // Footer Crafted with Catalyst link to Catalyst subscriptions/pricing
    const catalystLink = screen.getByRole("link", {
      name: /Crafted with Catalyst/i,
    });
    expect(catalystLink).toHaveAttribute("href", "https://catalyst.zoho.com/pricing.html");

    // Single Privacy Policy footer button opens structured Privacy Policy modal
    fireEvent.click(screen.getByRole("button", { name: "Privacy Policy" }));
    expect(screen.getByRole("heading", { name: "Privacy Policy" })).toBeInTheDocument();
    expect(screen.getByText(/Personal Information We Collect or Process/i)).toBeInTheDocument();
    expect(screen.getByText(/Relationship with Zoho Catalyst & Stripe/i)).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: /Zoho Catalyst Support & Contact page/i }),
    ).toHaveAttribute("href", "https://docs.zohocatalyst.com/help/contact-support.html");

    fireEvent.click(screen.getByRole("button", { name: "Close privacy policy" }));
    expect(screen.queryByRole("heading", { name: "Privacy Policy" })).not.toBeInTheDocument();
  });
});
