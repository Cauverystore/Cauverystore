import unittest
from unittest import mock

from agents import supplier
from agents.http import HttpError

JSONLD_PAGE = """<html><head>
<meta property="og:title" content="Wrong title from OG">
<script type="application/ld+json">{"@context":"https://schema.org","@type":"Organization","name":"Factori"}</script>
<script type="application/ld+json">
{"@context":"https://schema.org","@graph":[{"@type":"BreadcrumbList","itemListElement":[]},
 {"@type":"Product","name":"Steel Lunch Box 3 Tier","description":"<p>Three &amp; tight lids.</p>",
  "image":["/img/a.jpg",{"@type":"ImageObject","url":"https://cdn.factori.com/b.jpg"}],
  "sku":"LB-3","brand":{"@type":"Brand","name":"Kitchenly"},
  "offers":[{"@type":"Offer","price":"1,299.00","priceCurrency":"INR","availability":"https://schema.org/InStock",
             "priceSpecification":{"@type":"UnitPriceSpecification","priceType":"https://schema.org/ListPrice","price":1999}},
            {"@type":"Offer","price":"249","priceCurrency":"INR","availability":"https://schema.org/OutOfStock"}]}]}
</script></head><body><p>Country of Origin: India</p></body></html>"""

OG_PAGE = """<html><head>
<meta property="og:type" content="product">
<meta property="og:title" content="Cotton Bath Towel">
<meta property="og:description" content="Soft 500 GSM towel">
<meta property="og:image" content="//images.example-cdn.com/t1.jpg">
<meta content="349" property="product:price:amount">
<meta property="product:price:currency" content="INR">
<meta property="product:availability" content="out of stock">
</head></html>"""

HOME_PAGE = """<html><head><meta property="og:type" content="website">
<meta property="og:title" content="Factori - Wholesale marketplace"></head><body>Shop now</body></html>"""


class CleanLinkTest(unittest.TestCase):
    def test_strips_tracking_tags(self):
        self.assertEqual(
            supplier.clean_link("https://retailing.factori.com/p/lunch-box?id=7&gad_source=1&gad_campaignid=24015&"
                                "gclid=CjwKCA&utm_source=google&utm_medium=cpc&fbclid=x#reviews"),
            "https://retailing.factori.com/p/lunch-box?id=7")

    def test_http_becomes_https(self):
        self.assertEqual(supplier.clean_link("http://example.com/item/9"), "https://example.com/item/9")

    def test_homepage_with_ad_tags_is_refused(self):
        with self.assertRaises(supplier.SupplierError) as e:
            supplier.check_link("https://retailing.factori.com/?gad_source=1&gad_campaignid=24015941695&gclid=CjwKCAiA")
        self.assertIn("home page", str(e.exception))

    def test_private_addresses_are_refused(self):
        for bad in ("https://169.254.169.254/latest/meta", "https://localhost/item", "https://db.railway.internal/x",
                    "https://example.com:8443/item", "https://user@example.com/item", "ftp://example.com/item",
                    "https://intranet/item"):
            with self.assertRaises(supplier.SupplierError, msg=bad):
                supplier.check_link(bad)

    def test_old_suppliers_still_need_product_links(self):
        with self.assertRaises(supplier.SupplierError):
            supplier.check_link("https://deodap.in/collections/kitchen")
        self.assertEqual(supplier.check_link("https://deodap.in/products/a?utm_source=x")[0], "https://deodap.in/products/a")

    def test_private_names_are_refused_before_reading(self):
        with mock.patch.object(supplier.socket, "getaddrinfo", return_value=[(2, 1, 6, "", ("10.0.0.5", 443))]):
            with self.assertRaises(supplier.SupplierError):
                supplier._resolve_public("sneaky.example.com")

    def test_supplier_name_from_domain(self):
        self.assertEqual(supplier.supplier_name("retailing.factori.com"), "Factori")
        self.assertEqual(supplier.supplier_name("www.deodap.in"), "DeoDap")
        self.assertEqual(supplier.supplier_name("shop.best-wholesale.co.in"), "Best Wholesale")


class ParsePageTest(unittest.TestCase):
    def test_jsonld_product(self):
        sp = supplier.parse_product_page(JSONLD_PAGE, "https://retailing.factori.com/p/lunch-box")
        self.assertEqual(sp.title, "Steel Lunch Box 3 Tier")       # JSON-LD wins over Open Graph
        self.assertEqual(sp.description, "Three & tight lids.")
        self.assertEqual(sp.price, 249.0)                           # lowest offer
        self.assertTrue(sp.available)                               # at least one offer in stock
        self.assertEqual(sp.sku, "LB-3")
        self.assertEqual(sp.vendor, "Kitchenly")
        self.assertEqual(sp.image_urls, ["https://retailing.factori.com/img/a.jpg", "https://cdn.factori.com/b.jpg"])
        self.assertEqual(sp.country_of_origin, "India")
        self.assertEqual(sp.supplier_name, "Factori")
        self.assertEqual(sp.notes, [])

    def test_jsonld_list_price_is_mrp(self):
        page = JSONLD_PAGE.replace(',\n            {"@type":"Offer","price":"249","priceCurrency":"INR","availability":"https://schema.org/OutOfStock"}', "")
        sp = supplier.parse_product_page(page, "https://retailing.factori.com/p/lunch-box")
        self.assertEqual((sp.price, sp.compare_at_price), (1299.0, 1999.0))

    def test_open_graph_fallback(self):
        sp = supplier.parse_product_page(OG_PAGE, "https://towels.example.com/towel")
        self.assertEqual(sp.title, "Cotton Bath Towel")
        self.assertEqual(sp.price, 349.0)
        self.assertFalse(sp.available)
        self.assertEqual(sp.image_urls, ["https://images.example-cdn.com/t1.jpg"])
        self.assertEqual(sp.supplier_name, "Example")

    def test_unknown_stock_is_flagged(self):
        sp = supplier.parse_product_page(OG_PAGE.replace('<meta property="product:availability" content="out of stock">', ""),
                                         "https://towels.example.com/towel")
        self.assertTrue(sp.available)
        self.assertEqual(len(sp.notes), 1)

    def test_homepage_or_category_page_is_refused(self):
        with self.assertRaises(supplier.SupplierError) as e:
            supplier.parse_product_page(HOME_PAGE, "https://retailing.factori.com/category/kitchen")
        self.assertIn("single product", str(e.exception))

    def test_foreign_currency_is_refused(self):
        with self.assertRaises(supplier.SupplierError):
            supplier.parse_product_page(OG_PAGE.replace('content="INR"', 'content="USD"'), "https://x.example.com/t")


class FetchTest(unittest.TestCase):
    def setUp(self):
        p = mock.patch.object(supplier, "_resolve_public", return_value=None)
        p.start()
        self.addCleanup(p.stop)

    def test_reads_a_page_when_the_site_is_not_shopify(self):
        with mock.patch.object(supplier, "request_text", return_value=JSONLD_PAGE) as get:
            sp = supplier.fetch("https://retailing.factori.com/p/lunch-box?gclid=abc")
        get.assert_called_once_with("https://retailing.factori.com/p/lunch-box", timeout=30)
        self.assertEqual(sp.price, 249.0)

    def test_no_price_fails_unless_a_cost_was_typed(self):
        page = OG_PAGE.replace('<meta content="349" property="product:price:amount">', "")
        with mock.patch.object(supplier, "request_text", return_value=page):
            with self.assertRaises(supplier.SupplierError) as e:
                supplier.fetch("https://towels.example.com/towel")
            self.assertIn("No price", str(e.exception))
            self.assertIsNone(supplier.fetch("https://towels.example.com/towel", need_price=False).price)

    def test_other_shopify_shops_use_their_data_address(self):
        data = {"title": "Jute Bag", "variants": [{"sku": "JB1"}], "price": 9900, "available": True, "images": []}
        with mock.patch.object(supplier, "request_json", return_value=data) as js, \
                mock.patch.object(supplier, "request_text", return_value=""):
            sp = supplier.fetch("https://bags.example.com/collections/all/products/jute-bag?utm_source=ig")
        js.assert_called_once_with("GET", "https://bags.example.com/products/jute-bag.js", timeout=30)
        self.assertEqual((sp.title, sp.price, sp.sku, sp.supplier_name), ("Jute Bag", 99.0, "JB1", "Example"))

    def test_follows_redirects_only_within_the_same_site(self):
        moved = HttpError(301, "", "https://www.factori.com/p/lunch-box")
        with mock.patch.object(supplier, "request_text", side_effect=[moved, JSONLD_PAGE]):
            self.assertEqual(supplier.fetch("https://retailing.factori.com/p/lunch-box").title, "Steel Lunch Box 3 Tier")
        away = HttpError(302, "", "https://elsewhere.example/p")
        with mock.patch.object(supplier, "request_text", side_effect=[away]):
            with self.assertRaises(supplier.SupplierError):
                supplier.fetch("https://retailing.factori.com/p/lunch-box")

    def test_read_stock_for_a_page(self):
        with mock.patch.object(supplier, "request_text", return_value=OG_PAGE):
            self.assertEqual(supplier.read_stock("https://towels.example.com/towel"),
                             {"available": False, "cost": 349.0, "mrp": None})
        with mock.patch.object(supplier, "request_text", side_effect=HttpError(404, "")):
            self.assertFalse(supplier.read_stock("https://towels.example.com/towel")["available"])


if __name__ == "__main__":
    unittest.main()
