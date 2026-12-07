"""Reads one product from a supplier's website.

DeoDap and Baapstore (and any other Shopify shop) are read through the shop's public
/products/<handle>.js address. Any other wholesale site is read from the product page itself, in
this order: schema.org Product data (JSON-LD) first, then Open Graph / meta tags. A page that is not
one product (a home page, a category page) is refused with a plain reason.

Only public websites over https are read: never an IP address, a private name or another port.
"""

import html
import ipaddress
import json
import re
import socket
from dataclasses import dataclass, field
from urllib.parse import parse_qsl, urlencode, urljoin, urlparse, urlunparse

from .http import HttpError, request_json, request_text

# The suppliers the store started with. Their links must be /products/ links.
SHOPIFY_HOSTS = {"deodap.in", "www.deodap.in", "baapstore.com", "www.baapstore.com"}
ALLOWED_HOSTS = SHOPIFY_HOSTS  # older name, kept for anything that imports it
KNOWN_NAMES = {"deodap.in": "DeoDap", "baapstore.com": "Baapstore"}
_HANDLE = re.compile(r"/products/([A-Za-z0-9\-_%.]+?)(?:\.js|\.json)?/?$")

# Ad and analytics tags added to links (Google Ads, Facebook, email tools ...). They are not part of
# the product's address, so they are removed before the link is stored or read.
_TRACKING = re.compile(
    r"(?i)^(utm_.*|gclid|gclsrc|gad_source|gad_campaignid|gbraid|wbraid|dclid|fbclid|msclkid|yclid|"
    r"igshid|mc_cid|mc_eid|_ga|_gl|_hsenc|_hsmi|srsltid|ref|ref_src|spm|scm|trk|si)$")
_PRIVATE_SUFFIXES = (".local", ".localhost", ".internal", ".lan", ".home", ".corp", ".intranet")
_SECOND_LEVEL = {"co", "com", "net", "org", "gov", "ac", "edu", "firm", "gen", "ind", "res"}


class SupplierError(Exception):
    pass


@dataclass
class SupplierProduct:
    url: str
    title: str
    vendor: str
    product_type: str
    description: str
    tags: list = field(default_factory=list)
    price: float | None = None          # rupees
    compare_at_price: float | None = None
    available: bool = False
    image_urls: list = field(default_factory=list)
    sku: str = ""                       # the supplier's own item code (first variant)
    country_of_origin: str = ""         # as stated on the supplier's product page, e.g. "India"
    supplier_name: str = ""             # e.g. "DeoDap", "Factori" (from the site's address)
    notes: list = field(default_factory=list)  # things the admin should check, added to the draft's warnings


# ------------------------------------------------------------------ links

def clean_link(link: str) -> str:
    """The link without ad-tracking tags or a #fragment; http is upgraded to https."""
    u = urlparse((link or "").strip())
    scheme = "https" if (u.scheme or "").lower() in ("http", "https") else (u.scheme or "").lower()
    query = urlencode([(k, v) for k, v in parse_qsl(u.query, keep_blank_values=True) if not _TRACKING.match(k)])
    return urlunparse((scheme, u.netloc, u.path or "", "", query, ""))


def base_domain(host: str) -> str:
    """retailing.factori.com -> factori.com, shop.example.co.in -> example.co.in."""
    parts = (host or "").lower().rstrip(".").split(".")
    if len(parts) >= 3 and len(parts[-1]) == 2 and parts[-2] in _SECOND_LEVEL:
        return ".".join(parts[-3:])
    return ".".join(parts[-2:])


def supplier_name(host: str) -> str:
    """A short label for the supplier, taken from the site's address: factori.com -> "Factori"."""
    base = base_domain(host)
    if base in KNOWN_NAMES:
        return KNOWN_NAMES[base]
    label = base.split(".")[0]
    return " ".join(w.capitalize() for w in re.split(r"[-_]+", label) if w)


def _is_ip(host: str) -> bool:
    try:
        ipaddress.ip_address(host.strip("[]"))
        return True
    except ValueError:
        return False


def check_link(link: str) -> tuple[str, str]:
    """Returns (clean link, host) for a link the agent may read, or raises SupplierError."""
    url = clean_link(link)
    u = urlparse(url)
    if u.scheme != "https":
        raise SupplierError("This is not a website link. Copy the product page's address from your browser.")
    host = (u.hostname or "").lower()
    if (not host or _is_ip(host) or "." not in host or host.endswith(_PRIVATE_SUFFIXES) or host == "localhost"
            or u.username or u.password or u.port not in (None, 443)):
        raise SupplierError("This link is not a public website address, so it cannot be read.")
    if (u.path or "/") == "/" and not u.query:
        raise SupplierError("This is the website's home page, not one product. Open the product on the "
                            "supplier's site and copy that page's link.")
    if host in SHOPIFY_HOSTS and not _HANDLE.search(u.path or ""):
        raise SupplierError("Not a single-product link.")
    return url, host


def product_js_url(link: str) -> str:
    """The Shopify data address for a DeoDap or Baapstore product link."""
    u = urlparse(link.strip())
    host = (u.hostname or "").lower()
    if u.scheme != "https" or host not in SHOPIFY_HOSTS:
        raise SupplierError("Only DeoDap and Baapstore product links are supported.")
    m = _HANDLE.search(u.path or "")
    if not m:
        raise SupplierError("Not a single-product link.")
    return f"https://{host}/products/{m.group(1)}.js"


def _resolve_public(host: str) -> None:
    """Refuses a name that points at a private or local address (so a page cannot make the agent
    read the server's own network)."""
    try:
        infos = socket.getaddrinfo(host, 443, proto=socket.IPPROTO_TCP)
    except OSError:
        raise SupplierError("Could not find the supplier's website. Check the link.") from None
    for info in infos:
        ip = ipaddress.ip_address(info[4][0].split("%")[0])
        if not ip.is_global:
            raise SupplierError("This link is not a public website address, so it cannot be read.")


# ------------------------------------------------------------------ text helpers

def html_to_text(s: str) -> str:
    s = re.sub(r"(?i)<br\s*/?>|</p>|</li>|</h[1-6]>", "\n", s or "")
    s = re.sub(r"(?i)<li[^>]*>", "- ", s)
    s = re.sub(r"<[^>]+>", " ", s)
    s = html.unescape(s)
    s = re.sub(r"[ \t]+", " ", s)
    s = re.sub(r"\s*\n\s*", "\n", s).strip()
    return s[:6000]


_ORIGIN = re.compile(r"(?i)country\s+of\s+origin\s*[:\-]*\s*([A-Za-z][A-Za-z .]{1,30}?)\s*(?:GST|HSN|MRP|View|Net|Manufactur|Pack|Import|\||$)")


def origin_from_page(page_html: str) -> str:
    """Finds "Country Of Origin :- India" on a supplier's product page. Returns "" if not stated."""
    text = html.unescape(re.sub(r"<[^>]+>", " ", re.sub(r"(?is)<(script|style)\b.*?</\1>", " ", page_html or "")))
    m = _ORIGIN.search(re.sub(r"\s+", " ", text))
    return m.group(1).strip().rstrip(".").title() if m else ""


def _rupees(paise) -> float | None:
    try:
        v = float(paise)
    except (TypeError, ValueError):
        return None
    return round(v / 100, 2) if v > 0 else None


def _amount(value) -> float | None:
    """A price written as a number or text ("1,299.00", "₹ 499") in rupees."""
    if isinstance(value, bool) or value is None:
        return None
    if isinstance(value, (int, float)):
        v = float(value)
    else:
        m = re.search(r"\d[\d,]*(?:\.\d+)?", str(value))
        if not m:
            return None
        try:
            v = float(m.group(0).replace(",", ""))
        except ValueError:
            return None
    return round(v, 2) if v > 0 else None


# ------------------------------------------------------------------ reading a product page

_LD_SCRIPT = re.compile(r"(?is)<script\b[^>]*type\s*=\s*[\"']?application/ld\+json[\"']?[^>]*>(.*?)</script>")
_TAG = re.compile(r"(?is)<(?:meta|link|span|div|p|data)\b[^>]*>")
_ATTR = re.compile(r"""([a-zA-Z_:][-a-zA-Z0-9_:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+))""")


def _types(o: dict) -> set:
    t = o.get("@type")
    ts = t if isinstance(t, list) else [t]
    return {str(x).rsplit("/", 1)[-1].rsplit(":", 1)[-1].lower() for x in ts if x}


def _walk(o):
    if isinstance(o, dict):
        yield o
        for v in o.values():
            yield from _walk(v)
    elif isinstance(o, list):
        for v in o:
            yield from _walk(v)


def _jsonld_product(page_html: str) -> dict | None:
    for raw in _LD_SCRIPT.findall(page_html or ""):
        raw = raw.strip().removeprefix("<!--").removesuffix("-->").strip()
        raw = re.sub(r"^\s*//\s*<!\[CDATA\[|//\s*\]\]>\s*$", "", raw).strip()
        try:
            data = json.loads(raw)
        except ValueError:
            try:
                data = json.loads(re.sub(r",\s*([}\]])", r"\1", raw))  # a stray trailing comma
            except ValueError:
                continue
        for o in _walk(data):
            if _types(o) & {"product", "productgroup", "individualproduct", "productmodel"} and o.get("name"):
                return o
    return None


def _meta(page_html: str) -> dict:
    """property/name/itemprop -> list of content values, from <meta> and itemprop tags."""
    out: dict[str, list] = {}
    for tag in _TAG.findall(page_html or ""):
        attrs = {}
        for m in _ATTR.finditer(tag):
            attrs[m.group(1).lower()] = html.unescape(m.group(2) if m.group(2) is not None else
                                                      m.group(3) if m.group(3) is not None else m.group(4))
        key = attrs.get("property") or attrs.get("name") or attrs.get("itemprop")
        value = attrs.get("content") or (attrs.get("href") if "itemprop" in attrs else None)
        if key and value:
            out.setdefault(key.strip().lower(), []).append(value.strip())
    return out


def _first(meta: dict, *keys) -> str:
    for k in keys:
        for v in meta.get(k) or []:
            if v:
                return v
    return ""


def _text(v) -> str:
    if isinstance(v, dict):
        return _text(v.get("name") or v.get("@value") or "")
    if isinstance(v, list):
        return _text(v[0]) if v else ""
    return str(v or "").strip()


def _image_links(v) -> list:
    if isinstance(v, list):
        return [x for i in v for x in _image_links(i)]
    if isinstance(v, dict):
        return _image_links(v.get("url") or v.get("contentUrl") or "")
    return [str(v)] if v else []


def _offers(product: dict) -> list:
    offers = product.get("offers")
    if not offers and isinstance(product.get("hasVariant"), list):
        offers = [v.get("offers") for v in product["hasVariant"] if isinstance(v, dict) and v.get("offers")]
    out = []
    for o in _walk(offers or []):
        if _types(o) & {"offer", "aggregateoffer"} or "price" in o or "lowPrice" in o:
            out.append(o)
    return out


def _availability(value: str) -> bool | None:
    v = re.sub(r"[^a-z]", "", (value or "").rsplit("/", 1)[-1].lower())
    if not v:
        return None
    if v in ("outofstock", "soldout", "discontinued", "oos", "notavailable", "unavailable"):
        return False
    if v in ("instock", "limitedavailability", "instoreonly", "onlineonly", "preorder", "presale", "backorder",
             "available", "true", "yes"):
        return True
    return None


# factori.com shows no Product data; its "add to cart" form carries the product instead:
# data-product-name, data-mrp, data-stock, data-gst (percent) and data-below-hundred-units, a
# {quantity: price per piece} map. Those prices are before GST, so GST is added to get the cost.
_CART_FORM = re.compile(r'<form\b[^>]*\bdata-below-hundred-units\s*=\s*"[^"]*"[^>]*>', re.S | re.I)
_TAG_ATTR = re.compile(r'\b(data-[a-z0-9-]+)\s*=\s*"([^"]*)"', re.I)
_BULK_TITLE_TAIL = re.compile(r"\s+(in\s+)?bulk\b.*$", re.I)


def _cart_form_product(page_html: str) -> dict | None:
    """The product from a factori-style cart form, or None if the page has none."""
    m = _CART_FORM.search(page_html)
    if not m:
        return None
    attrs = {k.lower(): html.unescape(v) for k, v in _TAG_ATTR.findall(m.group(0))}
    try:
        ladder = json.loads(attrs.get("data-below-hundred-units") or "{}")
    except ValueError:
        return None
    if not isinstance(ladder, dict) or not ladder:
        return None
    try:
        moq = max(1, int(float(attrs.get("data-moq") or 1)))
    except ValueError:
        moq = 1
    before_gst = _amount(ladder.get(str(moq)))
    if before_gst is None:
        firsts = sorted((int(k), v) for k, v in ladder.items() if str(k).isdigit())
        before_gst = _amount(firsts[0][1]) if firsts else None
    if before_gst is None:
        return None
    gst = _amount(attrs.get("data-gst")) or 0.0
    try:
        stock = int(float(attrs.get("data-stock") or attrs.get("data-stock-available") or 0))
    except ValueError:
        stock = 0
    return {
        "name": (attrs.get("data-product-name") or "").strip(),
        "cost": round(before_gst * (1 + gst / 100), 2),
        "before_gst": before_gst,
        "gst": gst,
        "moq": moq,
        "mrp": _amount(attrs.get("data-mrp")),
        "stock": stock,
        "thumb": (attrs.get("data-product-thumb") or "").strip(),
    }


def parse_product_page(page_html: str, url: str) -> SupplierProduct:
    """Reads one product from a page's own data. Raises SupplierError if it is not a product page."""
    host = (urlparse(url).hostname or "").lower()
    ld = _jsonld_product(page_html) or {}
    meta = _meta(page_html)
    og_type = _first(meta, "og:type").lower()
    meta_price = _amount(_first(meta, "product:price:amount", "og:price:amount", "product:sale_price:amount", "price"))
    cart = None if ld else _cart_form_product(page_html)
    if cart:
        return _cart_form_supplier_product(cart, meta, page_html, url, host)
    if not ld and og_type not in ("product", "og:product", "product.item") and meta_price is None:
        raise SupplierError("This page does not look like a single product (it may be a home or category "
                            "page). Open one product on the supplier's site and copy that page's link.")

    title = _text(ld.get("name")) or _first(meta, "og:title", "twitter:title", "name")
    description = html_to_text(_text(ld.get("description"))) or html_to_text(
        _first(meta, "og:description", "description", "twitter:description"))

    price = mrp = None
    currency, available = "", None
    for o in _offers(ld):
        p = _amount(o.get("price") if o.get("price") not in (None, "") else o.get("lowPrice"))
        if p is not None and (price is None or p < price):
            price, currency = p, _text(o.get("priceCurrency"))
            for spec in _walk(o.get("priceSpecification") or []):
                if "listprice" in str(spec.get("priceType", "")).lower():
                    mrp = _amount(spec.get("price"))
        a = _availability(_text(o.get("availability")))
        if a is not None:
            available = a if available is None else (available or a)
    if price is None:
        price = meta_price
        currency = _first(meta, "product:price:currency", "og:price:currency", "pricecurrency")
    if mrp is None:
        mrp = _amount(_first(meta, "product:original_price:amount"))
    if currency and currency.upper() not in ("INR", "RS", "₹"):
        raise SupplierError(f"The price on this page is not in rupees ({currency}), so it was not drafted.")
    if available is None:
        available = _availability(_first(meta, "product:availability", "og:availability", "availability"))

    images, seen = [], set()
    for link in _image_links(ld.get("image")) + (meta.get("og:image:secure_url") or []) + (meta.get("og:image") or []):
        s = urljoin(url, link.strip())
        if s.startswith("https://") and s not in seen:
            seen.add(s)
            images.append(s)

    notes = []
    if available is None:
        notes.append("The supplier's page does not say whether it is in stock. Check before selling.")
    return SupplierProduct(
        url=url,
        title=title[:300],
        vendor=_text(ld.get("brand")) or _first(meta, "product:brand", "og:brand", "brand"),
        product_type=_text(ld.get("category")),
        description=description,
        price=price,
        compare_at_price=mrp,
        available=available is not False,
        image_urls=images[:8],
        sku=(_text(ld.get("sku")) or _text(ld.get("mpn")) or _first(meta, "product:retailer_item_id", "sku"))[:60],
        country_of_origin=origin_from_page(page_html) or _text(ld.get("countryOfOrigin")).title(),
        supplier_name=supplier_name(host),
        notes=notes,
    )


def _cart_form_supplier_product(cart: dict, meta: dict, page_html: str, url: str, host: str) -> SupplierProduct:
    title = cart["name"] or _BULK_TITLE_TAIL.sub("", _first(meta, "og:title", "twitter:title"))
    images, seen = [], set()
    for link in (meta.get("og:image") or []) + ([cart["thumb"]] if cart["thumb"] else []):
        s = urljoin(url, link.strip())
        if s.startswith("https://") and s not in seen:
            seen.add(s)
            images.append(s)
    for m in re.finditer(r'itemprop="image"\s+content="([^"]+)"', page_html):
        s = urljoin(url, html.unescape(m.group(1)).strip())
        if s.startswith("https://") and s not in seen:
            seen.add(s)
            images.append(s)
    notes = [f"Cost is the supplier's price for {cart['moq']} piece(s): Rs {cart['before_gst']:.2f} "
             f"+ {cart['gst']:g}% GST = Rs {cart['cost']:.2f}. Buying more lowers it."]
    if cart["stock"] <= 0:
        notes.append("The supplier shows no stock right now.")
    return SupplierProduct(
        url=url,
        title=title[:300],
        vendor="",
        product_type="",
        description=html_to_text(_first(meta, "og:description", "description", "twitter:description")),
        price=cart["cost"],
        compare_at_price=cart["mrp"],
        available=cart["stock"] > 0,
        image_urls=images[:8],
        sku=(re.search(r"(sku[a-z]*\d+)/?$", urlparse(url).path, re.I) or [None, ""])[1].upper()[:60],
        country_of_origin=origin_from_page(page_html),
        supplier_name=supplier_name(host),
        notes=notes,
    )


# ------------------------------------------------------------------ fetching

def _get_page(url: str, host: str) -> tuple[str, str]:
    """GET a page; follows at most 3 redirects, and only within the same supplier's site."""
    for _ in range(4):
        try:
            return request_text(url, timeout=30), url
        except HttpError as e:
            if e.status in (301, 302, 303, 307, 308) and e.location:
                nxt, nxt_host = check_link(urljoin(url, e.location))
                if base_domain(nxt_host) != base_domain(host):
                    raise SupplierError("The supplier's page sends visitors to another website, so it was not read.") from None
                _resolve_public(nxt_host)
                url = nxt
                continue
            if e.status in (404, 410):
                raise SupplierError("The supplier says this product no longer exists.") from None
            if e.status in (401, 403):
                raise SupplierError("The supplier's site would not show this page without logging in. "
                                    "Type your cost in the box, or add the product by hand.") from None
            raise SupplierError(f"The supplier's site did not answer ({e.status}).") from None
        except SupplierError:
            raise
        except Exception as e:  # network trouble
            raise SupplierError(f"Could not reach the supplier's site ({type(e).__name__}).") from None
    raise SupplierError("The supplier's page kept redirecting, so it was not read.")


def _shopify_product(p: dict, page_url: str, host: str) -> SupplierProduct:
    images = []
    for i in p.get("images") or []:
        s = str(i)
        if s.startswith("//"):
            s = "https:" + s
        if s.startswith("https://"):
            images.append(s)
    return SupplierProduct(
        url=page_url,
        title=str(p.get("title") or ""),
        vendor=str(p.get("vendor") or ""),
        product_type=str(p.get("type") or ""),
        description=html_to_text(str(p.get("description") or "")),
        tags=[str(t) for t in (p.get("tags") or [])],
        price=_rupees(p.get("price")),
        compare_at_price=_rupees(p.get("compare_at_price")),
        available=bool(p.get("available")),
        image_urls=images[:8],
        sku=next((str(v.get("sku")).strip() for v in (p.get("variants") or [])
                  if isinstance(v, dict) and v.get("sku")), ""),
        country_of_origin=_page_origin(page_url),
        supplier_name=supplier_name(host),
    )


def _try_shopify(url: str, host: str) -> dict | None:
    """Any shop on Shopify answers /products/<handle>.js. Returns None if this site does not."""
    m = _HANDLE.search(urlparse(url).path or "")
    if not m:
        return None
    try:
        p = request_json("GET", f"https://{host}/products/{m.group(1)}.js", timeout=30)
    except Exception:
        return None
    return p if isinstance(p, dict) and p.get("title") and isinstance(p.get("variants"), list) else None


def fetch(link: str, need_price: bool = True) -> SupplierProduct:
    url, host = check_link(link)
    if host in SHOPIFY_HOSTS:
        js = product_js_url(url)
        try:
            p = request_json("GET", js, timeout=30)
        except HttpError as e:
            if e.status == 404:
                raise SupplierError("The supplier says this product no longer exists.") from None
            raise SupplierError(f"The supplier's site did not answer ({e.status}).") from None
        except Exception as e:  # network trouble
            raise SupplierError(f"Could not reach the supplier's site ({type(e).__name__}).") from None
        if not isinstance(p, dict):
            raise SupplierError("The supplier's page could not be read.")
        return _shopify_product(p, js[:-3], host)

    _resolve_public(host)
    p = _try_shopify(url, host)
    if p is not None:
        m = _HANDLE.search(urlparse(url).path)
        sp = _shopify_product(p, f"https://{host}/products/{m.group(1)}", host)
    else:
        page, final_url = _get_page(url, host)
        sp = parse_product_page(page, final_url)
    if not sp.title.strip():
        raise SupplierError("No product name was found on this page. Check that the link opens one product.")
    if need_price and sp.price is None:
        raise SupplierError("No price was found on this page (the site may show prices only after logging in). "
                            "Queue the link again with your cost typed in the box.")
    return sp


def read_stock(link: str) -> dict:
    """What the supplier shows right now: {"available", "cost", "mrp"}. A product the supplier has
    removed counts as unavailable. Any other trouble raises SupplierError, so nothing is changed."""
    url, host = check_link(link)
    if host not in SHOPIFY_HOSTS:
        _resolve_public(host)
        p = _try_shopify(url, host)
        if p is None:
            try:
                page, final_url = _get_page(url, host)
            except SupplierError as e:
                if "no longer exists" in str(e):
                    return {"available": False, "cost": None, "mrp": None}
                raise
            sp = parse_product_page(page, final_url)
            if sp.notes:  # the page does not say whether it is in stock
                raise SupplierError("The supplier's page does not say whether it is in stock.")
            return {"available": sp.available, "cost": sp.price, "mrp": sp.compare_at_price}
    else:
        try:
            p = request_json("GET", product_js_url(url), timeout=30)
        except HttpError as e:
            if e.status == 404:
                return {"available": False, "cost": None, "mrp": None}
            raise SupplierError(f"The supplier's site did not answer ({e.status}).") from None
        except Exception as e:
            raise SupplierError(f"Could not read the supplier's site ({type(e).__name__}).") from None
    if not isinstance(p, dict) or not isinstance(p.get("available"), bool):
        raise SupplierError("The supplier's page could not be read.")
    return {"available": p["available"], "cost": _rupees(p.get("price")), "mrp": _rupees(p.get("compare_at_price"))}


def _page_origin(page_url: str) -> str:
    """The product page shows details the data feed leaves out (country of origin). Optional:
    if the page cannot be read, the draft simply has no origin and the admin fills it in."""
    try:
        return origin_from_page(request_text(page_url, timeout=30))
    except Exception:
        return ""
