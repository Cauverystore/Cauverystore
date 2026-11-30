import React from "react";
import { createRoot } from "react-dom/client";
import { act } from "react-dom/test-utils";
import AdminOrders from "./AdminOrders";
import api from "../../api/axios";
import { confirmAction } from "../../components/ConfirmDialog";

jest.mock("../../api/axios", () => ({ __esModule: true, default: { get: jest.fn(), post: jest.fn(), put: jest.fn() } }));
jest.mock("../../components/ConfirmDialog", () => ({ confirmAction: jest.fn(), showMessage: jest.fn() }));

test("no courier is booked and no status changes until it is confirmed", async () => {
  globalThis.IS_REACT_ACT_ENVIRONMENT = true;
  api.get.mockImplementation((url) => Promise.resolve({ data: url.includes("shiprocket")
    ? { configured: true } : [{ id: 5, status: "PLACED", totalAmount: 10, createdAt: "2026-11-01" }] }));
  api.post.mockResolvedValue({ data: {} });
  const el = document.body.appendChild(document.createElement("div"));
  const root = createRoot(el);
  await act(async () => { root.render(<AdminOrders />); });
  const button = (name) => [...el.querySelectorAll("button")].find((b) => b.textContent.trim() === name);

  confirmAction.mockResolvedValue(false);
  await act(async () => { button("Ship with Shiprocket").click(); });
  await act(async () => { button("CONFIRMED").click(); });
  expect(api.post).not.toHaveBeenCalled();
  expect(api.put).not.toHaveBeenCalled();

  confirmAction.mockResolvedValue(true);
  await act(async () => { button("Ship with Shiprocket").click(); });
  expect(api.post).toHaveBeenCalledWith("/api/admin/orders/5/shiprocket");
  await act(async () => { root.unmount(); });
});
