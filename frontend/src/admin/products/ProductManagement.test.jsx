import React from "react";
import { createRoot } from "react-dom/client";
import { act } from "react-dom/test-utils";
import ProductManagement from "./ProductManagement";
import api from "../../api/axios";

const mockHsnPicker = jest.fn(() => null);

jest.mock("../../api/axios", () => ({ __esModule: true, default: { defaults: { baseURL: "" }, get: jest.fn(), post: jest.fn(), put: jest.fn(), delete: jest.fn() } }));
jest.mock("react-router-dom", () => ({ useNavigate: () => jest.fn() }), { virtual: true });
jest.mock("../../hooks/useAltText", () => ({ __esModule: true, default: () => ({ product: (n) => n }) }));
jest.mock("../../components/ConfirmDialog", () => ({ confirmAction: jest.fn() }));
jest.mock("./HsnPicker", () => ({ __esModule: true, default: (props) => mockHsnPicker(props) }));
jest.mock("./GstRateChoice", () => ({ __esModule: true, default: () => null }));
jest.mock("./GstPreview", () => ({ __esModule: true, default: () => null }));
jest.mock("./ProductImagePicker", () => ({ __esModule: true, default: () => null, uploadProductImages: jest.fn() }));
jest.mock("./BulkUploadInstructions", () => ({ __esModule: true, default: () => null }));
jest.mock("./SellerOrigin", () => ({ __esModule: true, default: ({ onChange }) => <button onClick={() => onChange(46)}>Pick seller</button> }));

const categories = [{ id: 3, name: "Electronics" }, { id: 7, name: "Fashion" }];
const products = [{ id: 85, name: "Polo", price: 450, stock: 30, active: true, category: { id: 7, name: "Fashion" } }];

let el, root;
const button = (name) => [...el.querySelectorAll("button")].find((b) => b.textContent === name);
const input = (label) => [...el.querySelectorAll("label")].find((l) => l.textContent === label).parentElement.querySelector("input");
const type = (node, value) => act(async () => {
  const proto = node.tagName === "SELECT" ? HTMLSelectElement.prototype : HTMLInputElement.prototype;
  Object.getOwnPropertyDescriptor(proto, "value").set.call(node, value);
  node.dispatchEvent(new Event(node.tagName === "SELECT" ? "change" : "input", { bubbles: true }));
});
const click = (name) => act(async () => { button(name).click(); });
const lastPickerCategory = () => mockHsnPicker.mock.calls[mockHsnPicker.mock.calls.length - 1][0].categoryId;

beforeEach(async () => {
  globalThis.IS_REACT_ACT_ENVIRONMENT = true;
  mockHsnPicker.mockReset().mockReturnValue(null);
  api.get.mockReset().mockImplementation((url) => Promise.resolve({ data: url === "/api/categories" ? categories : products }));
  api.post.mockReset().mockResolvedValue({ data: { id: 90 } });
  el = document.body.appendChild(document.createElement("div"));
  root = createRoot(el);
  await act(async () => { root.render(<ProductManagement />); });
});

afterEach(async () => { await act(async () => { root.unmount(); }); el.remove(); });

const fillRequired = async () => {
  await type(input("Product Name *"), "T-shirt");
  await type(input("Price incl. GST (₹) *"), "450");
  await type(input("Stock *"), "30");
  await click("Pick seller");
};

test("a new product is sent with its category id", async () => {
  await fillRequired();
  await type(el.querySelector("#pm-category"), "7");
  expect(lastPickerCategory()).toBe("7");
  await click("Create Product");
  expect(api.post).toHaveBeenCalledTimes(1);
  expect(api.post.mock.calls[0][0]).toBe("/api/admin/products/add");
  expect(api.post.mock.calls[0][1].category).toEqual({ id: 7 });
});

test("a product is not created until a category is chosen", async () => {
  await fillRequired();
  await click("Create Product");
  expect(api.post).not.toHaveBeenCalled();
  expect(el.textContent).toContain("Choose a category.");
});

test("the edit form looks up HSN suggestions by category id", async () => {
  await click("Products");
  await click("Edit");
  expect(lastPickerCategory()).toBe(7);
});

test("a list that cannot be read shows an error, not an empty shop", async () => {
  api.get.mockImplementation((url) => Promise.resolve({ data: url === "/api/categories" ? categories : '[{"id":85}]{"error":"x"}' }));
  await click("Products");
  expect(el.textContent).toContain("could not be read");
  expect(el.textContent).toContain("Your products are safe");
});

test("saving an edit goes back to the list and loads it once", async () => {
  api.put.mockReset().mockResolvedValue({ data: {} });
  await click("Products");
  await click("Edit");
  api.get.mockClear();
  await click("Save Changes");
  expect(api.put).toHaveBeenCalledTimes(1);
  expect(api.get.mock.calls.filter(([url]) => url === "/api/admin/products/all")).toHaveLength(1);
  expect(el.textContent).toContain("Updated!");
  expect(el.textContent).toContain("Polo");
});
