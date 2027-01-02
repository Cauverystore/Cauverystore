import { productMetaDescription, localizedMetaDescription } from "./metaDescription";

const text = "A black polo T-shirt from Papillon Textiles, with a collar and a short button front.\n\n"
  + "It goes easily with jeans, trousers or shorts, for work or everyday wear.\n\nColour: Black";

test("uses the description written for search results", () => {
  expect(productMetaDescription({ metaDescription: " Black polo T-shirt. ", description: text })).toBe("Black polo T-shirt.");
});

test("without one, ends at a full sentence and never mid-sentence", () => {
  const d = productMetaDescription({ metaDescription: "", description: text });
  expect(d).toMatch(/\.$/);
  expect(d).not.toContain("…");
  expect(d.length).toBeLessThanOrEqual(160);
});

test("does not stop at a decimal point", () => {
  const d = productMetaDescription({ description: "A steel bottle that holds 1.5 litres of water and fits in a bag. " + "word ".repeat(40) });
  expect(d).toBe("A steel bottle that holds 1.5 litres of water and fits in a bag.");
});

test("one very long sentence is cut between words", () => {
  const d = productMetaDescription({ description: "word ".repeat(60) });
  expect(d).toMatch(/word…$/);
  expect(d.length).toBeLessThanOrEqual(160);
});

test("empty when there is nothing to use", () => {
  expect(productMetaDescription({})).toBe("");
});

test("a translated page does not fall back to the English search description", () => {
  const en = { metaDescription: "English", description: "Plain T-shirt" };
  expect(localizedMetaDescription({ metaDescription: "தமிழ்", description: "உரை" }, en)).toBe("தமிழ்");
  expect(localizedMetaDescription({ metaDescription: "English", description: "உரை" }, en)).toBe("");
  expect(localizedMetaDescription({ metaDescription: "English", description: "Plain T-shirt" }, en)).toBe("English");
});
