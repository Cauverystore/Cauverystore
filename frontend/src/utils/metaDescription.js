const MAX = 160;

const tidy = (text) => (text || "").replace(/\s+/g, " ").trim();

// Keep whole sentences that fit. Only a first sentence that is too long by itself is cut,
// at a word boundary.
const wholeSentences = (text) => {
  if (text.length <= MAX) return text;
  let end = 0;
  for (const m of text.slice(0, MAX + 1).matchAll(/[.!?।](?=\s)/g)) end = m.index + 1;
  if (end >= 40) return text.slice(0, end);
  const cut = text.slice(0, MAX - 1);
  const space = cut.lastIndexOf(" ");
  return cut.slice(0, space > 40 ? space : cut.length).replace(/[,.;:\s]+$/, "") + "…";
};

// The description written for search results wins; otherwise the start of the product text.
export const productMetaDescription = (product) =>
  wholeSentences(tidy(product?.metaDescription) || tidy(product?.description));

// The localized API repeats the English search description when it has no translation of it.
// On a page whose product text is translated, leave it out so the translated text is used.
export const localizedMetaDescription = (localized, original) => {
  const own = localized.metaDescription;
  if (own && own !== original.metaDescription) return own;
  const textTranslated = localized.description && localized.description !== original.description;
  return textTranslated ? "" : original.metaDescription;
};
