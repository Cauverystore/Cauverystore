import unittest

from agents import supplier

FACTORI_PAGE = """<html><head>
<meta property="og:type" content="website">
<meta property="og:title" content="Terracotta Jewellery Set bulk at wholesale price from manufacturer">
<meta property="og:description" content="Hand-painted terracotta set.">
<meta property="og:image" content="https://cdn.factori.com/set-3.webp?v=1">
<script type="application/ld+json">{"@context":"https://schema.org","@type":"Organization","name":"factori"}</script>
</head><body>
<form id="beta-cart-form" action="https://factori.com/cart/add" method="post"
  data-moq="1" data-stock="2" data-mrp="1802.5" data-gst="3"
  data-product-name="Terracotta Jewellery Set "
  data-product-thumb="https://cdn.factori.com/set-0.webp"
  data-below-hundred-units="{&quot;1&quot;:875,&quot;2&quot;:871.25,&quot;10&quot;:837.5}">
</form>
<span itemprop="image" content="https://cdn.factori.com/set-3.webp?v=1"></span>
</body></html>"""

URL = "https://factori.com/terracotta-jewellery/terracotta-jewellery-set-skufactori11772"


class CartFormSupplierTest(unittest.TestCase):
    def test_reads_factori_cart_form(self):
        p = supplier.parse_product_page(FACTORI_PAGE, URL)
        self.assertEqual(p.title, "Terracotta Jewellery Set")
        self.assertAlmostEqual(p.price, 901.25)          # 875 + 3% GST, price for one piece
        self.assertAlmostEqual(p.compare_at_price, 1802.5)
        self.assertTrue(p.available)
        self.assertEqual(p.image_urls, ["https://cdn.factori.com/set-3.webp?v=1", "https://cdn.factori.com/set-0.webp"])
        self.assertEqual(p.sku, "SKUFACTORI11772")
        self.assertEqual(p.supplier_name, "Factori")
        self.assertIn("3% GST", p.notes[0])

    def test_no_stock_is_flagged(self):
        p = supplier.parse_product_page(FACTORI_PAGE.replace('data-stock="2"', 'data-stock="0"'), URL)
        self.assertFalse(p.available)
        self.assertTrue(any("no stock" in n for n in p.notes))

    def test_page_without_cart_form_still_refused(self):
        page = FACTORI_PAGE.split("<form")[0] + "</body></html>"
        with self.assertRaises(supplier.SupplierError):
            supplier.parse_product_page(page, URL)


if __name__ == "__main__":
    unittest.main()
