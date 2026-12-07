import React from "react";
import { createRoot } from "react-dom/client";
import App from "./App.jsx";
import { startProductsRequest } from "./api.js";
import "./styles.css";

const initialProductsRequest = startProductsRequest();

createRoot(document.getElementById("root")).render(
  <React.StrictMode>
    <App initialProductsRequest={initialProductsRequest} />
  </React.StrictMode>,
);
