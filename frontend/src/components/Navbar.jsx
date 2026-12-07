import React, { useState, useRef, useEffect } from "react";
import { getDefaultRoute, hasCart } from "../utils/rolePermissions";
import { Link, useNavigate } from "react-router-dom";
import CartDrawer from "./CartDrawer";
import api from "../api/axios";
import { useTranslation } from "react-i18next";
import LanguageSelector from "./LanguageSelector";
import { getCategoryNames } from "../services/i18nService";
import i18n from "../i18n";
import useAltText from "../hooks/useAltText";

const Navbar = () => {
  const altText = useAltText();
  const { t, i18n } = useTranslation();
  const lang = (i18n.language || "en").slice(0, 2);
  const navigate = useNavigate();
  const token = !!localStorage.getItem("accessToken");
  const userRole = localStorage.getItem("role") || "";
  const userRoles = (() => {
    try {
      const parsed = JSON.parse(localStorage.getItem("roles") || "[]");
      return Array.isArray(parsed) && parsed.length > 0 ? parsed : [userRole];
    } catch { return [userRole]; }
  })();
  const [search, setSearch] = useState("");
  const [mobileSearch, setMobileSearch] = useState("");
  const [mobileOpen, setMobileOpen] = useState(false);
  const [scrolled, setScrolled] = useState(false);
  const [cartCount, setCartCount] = useState(0);
  const [cartDrawerOpen, setCartDrawerOpen] = useState(false);
  // Menu links come from the live category list so the menu never points at a
  // category the store does not have. "Deals" is the offers page, not a category.
  const [categories, setCategories] = useState([]);
  useEffect(() => {
    const keep = (r) => (Array.isArray(r.data) ? r.data : []).filter((c) => c && c.name);
    // Only categories that have products on sale, so the menu never leads to an empty page.
    // Falls back to the full list if the server has not got the newer endpoint yet.
    api.get("/api/categories/with-products")
      .then((r) => setCategories(keep(r)))
      .catch(() => api.get("/api/categories").then((r) => setCategories(keep(r))).catch(() => {}));
  }, []);
  // Category names in the chosen language (falls back to the English name when none is published).
  const [catNames, setCatNames] = useState({});
  useEffect(() => {
    if (lang === "en") { setCatNames({}); return; }
    getCategoryNames(lang).then((r) => setCatNames(r.data || {})).catch(() => {});
  }, [lang]);
  const navLinks = [...categories.map((c) => ({ key: c.name, label: catNames[c.id] || c.name, to: `/category/${c.name}` })), { key: "deals", label: t("nav.deals"), to: "/offers" }];
  const searchRef = useRef(null);
  const mobileMenuRef = useRef(null);
  const menuFocusRestore = useRef(null);

  useEffect(() => {
    if (!mobileOpen) return;
    menuFocusRestore.current = document.activeElement;
    const getFocusable = () => {
      const panel = mobileMenuRef.current;
      if (!panel) return [];
      return Array.from(panel.querySelectorAll('a, button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])'))
        .filter((el) => !el.disabled);
    };
    const onKeyDown = (e) => {
      if (e.key === "Escape") { setMobileOpen(false); return; }
      if (e.key === "Tab") {
        const els = getFocusable();
        if (els.length === 0) return;
        const first = els[0];
        const last = els[els.length - 1];
        if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
        else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
      }
    };
    const focusTimer = setTimeout(() => {
      const els = getFocusable();
      if (els.length > 0) els[0].focus();
    }, 60);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      clearTimeout(focusTimer);
      document.removeEventListener("keydown", onKeyDown);
      if (menuFocusRestore.current && typeof menuFocusRestore.current.focus === "function") {
        menuFocusRestore.current.focus();
      }
    };
  }, [mobileOpen]);

  useEffect(() => {
    const onScroll = () => setScrolled(window.scrollY > 40);
    window.addEventListener("scroll", onScroll, { passive: true });
    return () => window.removeEventListener("scroll", onScroll);
  }, []);

  useEffect(() => {
    // Staff and sellers have no cart; asking for one only gets "access denied".
    if (!token || !hasCart()) return;
    let cancelled = false;
    const refreshCartCount = () => {
      import("../services/cartService").then(({ getCart }) => {
        getCart().then(res => {
          if (!cancelled) {
            const data = res.data;
            setCartCount(data?.totalItems ?? (Array.isArray(data) ? data.length : 0));
          }
        }).catch(() => {});
      });
    };
    refreshCartCount();
    window.addEventListener("cart:updated", refreshCartCount);
    return () => { cancelled = true; window.removeEventListener("cart:updated", refreshCartCount); };
  }, [token]);

  const handleSearch = (e) => {
    e.preventDefault();
    if (search.trim()) navigate(`/search?q=${encodeURIComponent(search.trim())}`);
  };

  const handleMobileSearch = (e) => {
    e.preventDefault();
    if (mobileSearch.trim()) navigate(`/search?q=${encodeURIComponent(mobileSearch.trim())}`);
  };

  return (
    <>
      {/* Utility Bar */}
      <div className="sn-utility-bar" style={{
        background: "#004F5C", color: "#fff", fontSize: "0.75rem",
        padding: "0.35rem 1.5rem", display: "flex", justifyContent: "space-between",
        alignItems: "center", position: "sticky", top: 0, zIndex: 101
      }}>
        <div style={{ display: "flex", gap: "1.5rem", alignItems: "center" }}>
          <LanguageSelector />
        </div>
        <div style={{ display: "flex", gap: "1.25rem", alignItems: "center" }}>
          <Link to="/contact" style={{ color: "#fff", textDecoration: "none", opacity: 0.85 }}>{t("nav.support")}</Link>
          {["SUPER_ADMIN", "ADMIN", "EXECUTIVE"].some((r) => userRoles.includes(r)) ? (
            <Link to={getDefaultRoute(["SUPER_ADMIN", "ADMIN", "EXECUTIVE"].find((r) => userRoles.includes(r)))} style={{ color: "#CCEDF1", textDecoration: "none", opacity: 0.85 }}>{t("nav.adminDashboard")}</Link>
          ) : userRoles.includes("SELLER") ? (
            <Link to="/seller/dashboard" style={{ color: "#CCEDF1", textDecoration: "none", opacity: 0.85 }}>{t("nav.sellerDashboard")}</Link>
          ) : (
            <Link to="/seller/register" style={{ color: "#fff", textDecoration: "none", opacity: 0.85 }}>{t("nav.becomeSeller")}</Link>
          )}
          <Link to="/orders" style={{ color: "#fff", textDecoration: "none", opacity: 0.85 }}>{t("nav.ordersShort")}</Link>
          {token ? (
            <>
              <Link to="/profile" style={{ color: "#fff", textDecoration: "none", opacity: 0.85 }}>{t("nav.account")}</Link>
              <Link to="/logout" style={{ color: "#fca5a5", textDecoration: "none", opacity: 0.85 }}>{t("nav.logoutShort")}</Link>
            </>
          ) : (
            <Link to="/login" style={{ color: "#fff", textDecoration: "none", opacity: 0.85 }}>{t("nav.signIn")}</Link>
          )}
        </div>
      </div>

      {/* Main Header */}
      <header className={`sn-header ${scrolled ? "scrolled" : ""}`} style={{
        background: "#fff", borderBottom: "1px solid var(--color-border, #e2e8f0)",
        position: "sticky", top: "28px", zIndex: 100, transition: "box-shadow 0.2s",
        boxShadow: scrolled ? "0 2px 8px rgba(0,0,0,0.06)" : "none"
      }}>
        <div style={{
          maxWidth: "var(--container-max, 1200px)", margin: "0 auto",
          display: "flex", alignItems: "center", justifyContent: "space-between",
          padding: "0.6rem 1.5rem", gap: "1rem"
        }}>
          {/* Hamburger */}
          <button onClick={() => setMobileOpen(!mobileOpen)} style={{
            display: "none", background: "none", border: "none", cursor: "pointer",
            flexDirection: "column", gap: "4px", padding: "4px"
          }} className="sn-hamburger" aria-label={t("nav.menu")}>
            <span style={{ display: "block", width: 20, height: 2, background: "var(--gray-700)", borderRadius: 1 }} />
            <span style={{ display: "block", width: 20, height: 2, background: "var(--gray-700)", borderRadius: 1 }} />
            <span style={{ display: "block", width: 20, height: 2, background: "var(--gray-700)", borderRadius: 1 }} />
          </button>

          {/* Logo */}
          <Link to="/" style={{ display: "flex", alignItems: "center", textDecoration: "none", gap: "8px" }}>
            <img src="/images/logo.jpg" alt={altText.logo()} style={{ height: "2rem", width: "auto" }} />
            <span style={{ fontSize: "1.4rem", fontWeight: 800, color: "var(--color-primary, #00788C)", fontFamily: "var(--font-heading, Inter)" }}>Cauvery Store</span>
          </Link>

          {/* Search Bar */}
          <form onSubmit={handleSearch} style={{
            flex: 1, maxWidth: "520px", display: "flex",
            borderRadius: "12px", overflow: "hidden",
            border: "1.5px solid #99DBE3", background: "#EFFBF7"
          }}>
            <input
              ref={searchRef}
              type="text"
              placeholder={t("search.placeholder")}
              aria-label={t("search.ariaLabel")}
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              style={{
                flex: 1, padding: "0.55rem 0.75rem", border: "none",
                fontSize: "0.9rem", outline: "none", background: "transparent"
              }}
            />
            <button type="submit" aria-label={i18n.t("msgs.searchAria")} style={{
              padding: "0.55rem 1rem", background: "var(--color-primary, #00788C)",
              color: "#fff", border: "none", cursor: "pointer", display: "flex",
              alignItems: "center", justifyContent: "center"
            }}>
              <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5">
                <circle cx="11" cy="11" r="8"/><path d="M21 21l-4.35-4.35"/>
              </svg>
            </button>
          </form>

          {/* Header Actions */}
          <div className="sn-header-actions" style={{ display: "flex", alignItems: "center", gap: "0.75rem" }}>
            <button onClick={() => navigate(token ? "/profile" : "/login")} title={t("nav.accountShort")} style={{
              background: "none", border: "none", cursor: "pointer", display: "flex",
              flexDirection: "column", alignItems: "center", gap: "2px", padding: "0.25rem 0.4rem"
            }}>
              <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="var(--color-primary, #00788C)" strokeWidth="1.9">
                <path d="M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2"/><circle cx="12" cy="7" r="4"/>
              </svg>
              <span style={{ fontSize: "0.65rem", color: "var(--gray-600)", fontWeight: 500 }}>
                {token ? t("nav.accountShort") : t("nav.signIn")}
              </span>
            </button>
            <button onClick={() => navigate("/wishlist")} title={t("nav.wishlist")} style={{
              background: "none", border: "none", cursor: "pointer", display: "flex",
              flexDirection: "column", alignItems: "center", gap: "2px", padding: "0.25rem 0.4rem"
            }}>
              <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="var(--color-primary, #00788C)" strokeWidth="1.9">
                <path d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z"/>
              </svg>
              <span style={{ fontSize: "0.65rem", color: "var(--gray-600)", fontWeight: 500 }}>{t("nav.wishlist")}</span>
            </button>
            <button onClick={() => setCartDrawerOpen(true)} title={t("nav.cart")} style={{
              background: "none", border: "none", cursor: "pointer", display: "flex",
              flexDirection: "column", alignItems: "center", gap: "2px", padding: "0.25rem 0.4rem", position: "relative"
            }}>
              <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="var(--color-primary, #00788C)" strokeWidth="1.9">
                <circle cx="9" cy="21" r="1"/><circle cx="20" cy="21" r="1"/>
                <path d="M1 1h4l2.68 13.39a2 2 0 0 0 2 1.61h9.72a2 2 0 0 0 2-1.61L23 6H6"/>
              </svg>
              <span style={{ fontSize: "0.65rem", color: "var(--gray-600)", fontWeight: 500 }}>{t("nav.cart")}</span>
              {cartCount > 0 && (
                <span style={{
                  position: "absolute", top: 0, right: 0,
                  background: "var(--color-primary, #00788C)", color: "#fff",
                  fontSize: "0.6rem", fontWeight: 700, minWidth: 16, height: 16,
                  borderRadius: "50%", display: "flex", alignItems: "center", justifyContent: "center",
                  lineHeight: 1
                }}>{cartCount}</span>
              )}
            </button>
          </div>
        </div>
      </header>

      {/* Category Navigation */}
      <nav style={{
        background: "#DDF3EE", borderBottom: "1px solid #CDE8EB",
        display: "flex", justifyContent: "center", overflowX: "auto",
        position: "sticky", top: "73px", zIndex: 99
      }}>
        <div style={{
          maxWidth: "var(--container-max, 1200px)", display: "flex",
          gap: "0.25rem", padding: "0 1rem", width: "100%"
        }}>
          {navLinks.map((item) => (
            <Link key={item.key} to={item.to} style={{
              padding: "0.6rem 0.8rem", fontSize: "0.85rem", fontWeight: 500,
              color: "#004F5C", textDecoration: "none", whiteSpace: "nowrap",
              display: "flex", alignItems: "center", gap: "2px",
              transition: "color 0.15s", borderBottom: "2px solid transparent"
            }}
            onMouseEnter={(e) => { e.target.style.color = "var(--color-primary)"; e.target.style.borderBottomColor = "var(--color-primary)"; }}
            onMouseLeave={(e) => { e.target.style.color = ""; e.target.style.borderBottomColor = "transparent"; }}
            >
              {item.label}
              <svg width="10" height="10" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5">
                <path d="M6 9l6 6 6-6"/>
              </svg>
            </Link>
          ))}
        </div>
      </nav>

      {/* Mobile Search Bar (mobile web + app only, sits between category menu and page content) */}
      <form onSubmit={handleMobileSearch} className="sn-mobile-search-bar">
        <input
          type="text"
          placeholder={t("search.placeholder")}
          aria-label={t("search.ariaLabel")}
          value={mobileSearch}
          onChange={(e) => setMobileSearch(e.target.value)}
          className="sn-mobile-search-input"
        />
        <button type="submit" aria-label={t("search.button")} className="sn-mobile-search-submit">
          <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5">
            <circle cx="11" cy="11" r="8"/><path d="M21 21l-4.35-4.35"/>
          </svg>
        </button>
      </form>

      {/* Mobile Menu Overlay */}
      {mobileOpen && (
        <div style={{
          position: "fixed", inset: 0, background: "rgba(0,0,0,0.4)", zIndex: 200,
          display: "flex"
        }} onClick={() => setMobileOpen(false)}>
          <div ref={mobileMenuRef} role="dialog" aria-modal="true" aria-label={t("nav.menu")} style={{
            width: "280px", background: "#fff", height: "100%", overflowY: "auto",
            padding: "1rem", boxShadow: "2px 0 12px rgba(0,0,0,0.1)"
          }} onClick={(e) => e.stopPropagation()}>
            <div style={{
              display: "flex", justifyContent: "space-between", alignItems: "center",
              marginBottom: "1rem", paddingBottom: "0.75rem", borderBottom: "1px solid var(--color-border)"
            }}>
              <span style={{ fontWeight: 600, fontSize: "0.95rem" }}>
                {token ? t("nav.hello") : t("nav.welcome")}
              </span>
              <button onClick={() => setMobileOpen(false)} aria-label={t("nav.closeMenu")} style={{
                background: "none", border: "none", cursor: "pointer", fontSize: "1.2rem"
              }}>&times;</button>
            </div>
            {navLinks.map((item) => (
              <Link key={item.key} to={item.to} onClick={() => setMobileOpen(false)} style={{
                display: "block", padding: "0.6rem 0.5rem", fontSize: "0.9rem",
                color: "var(--gray-700)", textDecoration: "none", borderBottom: "1px solid var(--color-border-light)"
              }}>{item.label}</Link>
            ))}
            <div style={{ marginTop: "1rem", paddingTop: "0.75rem", borderTop: "1px solid var(--color-border)" }}>
              {token ? (
                <Link to="/profile" onClick={() => setMobileOpen(false)} style={{
                  display: "block", padding: "0.6rem 0.5rem", fontSize: "0.9rem",
                  color: "var(--color-primary)", textDecoration: "none", fontWeight: 600
                }}>{t("nav.account")}</Link>
              ) : (
                <Link to="/login" onClick={() => setMobileOpen(false)} style={{
                  display: "block", padding: "0.6rem 0.5rem", fontSize: "0.9rem",
                  color: "var(--color-primary)", textDecoration: "none", fontWeight: 600
                }}>{t("nav.signIn")}</Link>
              )}
            </div>
          </div>
        </div>
      )}

      <CartDrawer open={cartDrawerOpen} onClose={() => setCartDrawerOpen(false)} />

      <style>{`
        .sn-mobile-search-bar {
          display: none;
        }
        @media (max-width: 768px) {
          .sn-hamburger { display: flex !important; }
          .sn-utility-bar > div:last-child { display: none; }
          .sn-header > div > form { display: none !important; }
          .sn-header > div > nav { display: none; }
          .sn-header > div { padding: 0.6rem 1rem; }
          .sn-header > div > a span { font-size: 1.2rem !important; white-space: nowrap; }
          .sn-header-actions { gap: 0.25rem !important; }
          .sn-header-actions button > span:not([style*="absolute"]) { display: none; }
          .sn-mobile-search-bar {
            display: flex; align-items: center; gap: 0.5rem;
            background: #fff; padding: 0.6rem 1rem;
            border-bottom: 1px solid var(--color-border, #e2e8f0);
          }
        }
        .sn-mobile-search-bar .sn-mobile-search-input {
          flex: 1; padding: 0.6rem 0.85rem; border: 1.5px solid #99DBE3;
          border-right: none; border-radius: 12px 0 0 12px; background: #EFFBF7;
          font-size: 0.9rem; outline: none;
        }
        .sn-mobile-search-bar .sn-mobile-search-submit {
          padding: 0.55rem 1rem; background: var(--color-primary, #00788C);
          color: #fff; border: none; border-radius: 0 12px 12px 0;
          display: flex; align-items: center; justify-content: center; cursor: pointer;
        }
      `}</style>
    </>
  );
};

export default Navbar;
