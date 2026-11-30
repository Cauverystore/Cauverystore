import React from "react";
import { createRoot } from "react-dom/client";
import { act } from "react-dom/test-utils";
import AdminRefunds from "./AdminRefunds";
import api from "../../api/axios";
import { confirmAction } from "../../components/ConfirmDialog";

jest.mock("../../api/axios", () => ({ __esModule: true, default: { get: jest.fn(), post: jest.fn(), put: jest.fn() } }));
jest.mock("../../components/ConfirmDialog", () => ({ confirmAction: jest.fn(), showMessage: jest.fn() }));

test("a failed order refund can be tried again, and only after confirming the amount", async () => {
  globalThis.IS_REACT_ACT_ENVIRONMENT = true;
  api.get.mockResolvedValue({ data: [
    { id: 1, orderId: 11, amount: 41, status: "FAILED" },
    { id: 2, orderId: 12, amount: 50, status: "COMPLETED" },
    { id: 3, orderId: 13, amount: 60, status: "FAILED", returnRequestId: 4 },
  ] });
  api.post.mockResolvedValue({ data: { status: "COMPLETED" } });
  const el = document.body.appendChild(document.createElement("div"));
  const root = createRoot(el);
  await act(async () => { root.render(<AdminRefunds />); });

  const buttons = [...el.querySelectorAll("button")].filter((b) => b.textContent === "Try again");
  expect(buttons).toHaveLength(1);

  confirmAction.mockResolvedValue(false);
  await act(async () => { buttons[0].click(); });
  expect(confirmAction.mock.calls[0][0]).toContain("₹41.00");
  expect(api.post).not.toHaveBeenCalled();

  confirmAction.mockResolvedValue(true);
  await act(async () => { buttons[0].click(); });
  expect(api.post).toHaveBeenCalledTimes(1);
  expect(api.post).toHaveBeenCalledWith("/api/admin/refunds/1/retry");
  await act(async () => { root.unmount(); });
});
