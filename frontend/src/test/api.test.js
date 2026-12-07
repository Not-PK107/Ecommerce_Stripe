import { expect, test } from "vitest";
import { apiRequest, startProductsRequest } from "../api.js";

test("apiRequest sends JSON header only when body is present and parses JSON response", async () => {
  const originalFetch = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async (url, options) => {
    calls.push({ url, options });
    return new Response(JSON.stringify({ ok: true }), {
      status: 200,
      headers: { "Content-Type": "application/json" },
    });
  };

  try {
    const getResult = await apiRequest("/api/products");
    expect(getResult).toEqual({ ok: true });
    expect(calls[0].options.headers["Content-Type"]).toBeUndefined();
    expect(calls[0].options.credentials).toBe("same-origin");

    await apiRequest("/api/customers", {
      method: "POST",
      body: JSON.stringify({ email: "a@example.com" }),
    });
    expect(calls[1].options.headers["Content-Type"]).toBe("application/json");
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("apiRequest returns null for 204 No Content", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => new Response(null, { status: 204 });

  try {
    const result = await apiRequest("/api/products/1", { method: "DELETE" });
    expect(result).toBeNull();
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("apiRequest extracts message from JSON error and attaches HTTP status", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () =>
    new Response(JSON.stringify({ message: "Email already exists" }), {
      status: 409,
      headers: { "Content-Type": "application/json" },
    });

  try {
    await expect(
      apiRequest("/api/customers", { method: "POST", body: "{}" }),
    ).rejects.toMatchObject({ message: "Email already exists", status: 409 });
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("apiRequest falls back to plain-text body and handles network failures", async () => {
  const originalFetch = globalThis.fetch;

  globalThis.fetch = async () => new Response("Invalid signature", { status: 400 });
  try {
    await expect(
      apiRequest("/api/payments/webhook", { method: "POST", body: "{}" }),
    ).rejects.toMatchObject({ message: "Invalid signature", status: 400 });

    globalThis.fetch = async () => {
      throw new TypeError("Failed to fetch");
    };
    await expect(apiRequest("/api/products")).rejects.toThrow(/Could not connect to the shop API/);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("startProductsRequest wraps success and failure without rejecting", async () => {
  const originalFetch = globalThis.fetch;

  globalThis.fetch = async () =>
    new Response(JSON.stringify([{ productId: "p-1" }]), {
      status: 200,
      headers: { "Content-Type": "application/json" },
    });
  try {
    const okResult = await startProductsRequest();
    expect(okResult).toEqual({ ok: true, items: [{ productId: "p-1" }] });

    globalThis.fetch = async () => {
      throw new TypeError("Offline");
    };
    const errResult = await startProductsRequest();
    expect(errResult.ok).toBe(false);
    expect(errResult.error.message).toMatch(/Could not connect to the shop API/);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
