import React, { Suspense, lazy, useEffect } from "react";
import { BrowserRouter, Routes, Route, useLocation } from "react-router-dom";
import { AuthProvider } from "./context/AuthContext";
import { WishlistProvider } from "./context/WishlistContext";
import { Helmet, HelmetProvider } from "react-helmet-async";
import ProtectedRoute from "./components/ProtectedRoute";
import CustomerLayout from "./layouts/CustomerLayout";
import AdminLayout from "./layouts/AdminLayout";
import SuperAdminLayout from "./layouts/SuperAdminLayout";
import ImpersonationBanner from "./components/ImpersonationBanner";
import PasswordExpiryBanner from "./components/PasswordExpiryBanner";
import ChatWidget from "./components/ChatWidget";
import FeedbackTab from "./components/FeedbackTab";
import CookieBanner from "./components/CookieBanner";
import { ConfirmProvider } from "./components/ConfirmDialog";
import { trackPageView } from "./utils/analytics";
import LangRoutes from "./i18n/LangRoutes";
import { useTranslation } from "react-i18next";
import i18n from "./i18n";

const PageViewTracker = () => {
  const location = useLocation();
  useEffect(() => {
    trackPageView(location.pathname + location.search, document.title);
  }, [location.pathname, location.search]);
  return null;
};

const Home = lazy(() => import("./pages/Home"));
const ProductList = lazy(() => import("./pages/ProductList"));
const ProductDetails = lazy(() => import("./pages/ProductDetails"));
const Cart = lazy(() => import("./pages/Cart"));
const Checkout = lazy(() => import("./pages/Checkout"));
const Orders = lazy(() => import("./pages/Orders"));
const OrderDetail = lazy(() => import("./pages/OrderDetail"));
const OrderSuccess = lazy(() => import("./pages/OrderSuccess"));
const Login = lazy(() => import("./pages/Auth/Login"));
const Register = lazy(() => import("./pages/Auth/Register"));
const CompleteProfile = lazy(() => import("./pages/Auth/CompleteProfile"));
const SellerLayout = lazy(() => import("./layouts/SellerLayout"));
const ForgotPassword = lazy(() => import("./pages/Auth/ForgotPassword"));
const ResetPasswordLink = lazy(() => import("./pages/Auth/ResetPasswordLink"));
const Logout = lazy(() => import("./pages/Auth/Logout"));
const Unauthorized = lazy(() => import("./pages/Auth/Unauthorized"));
const Profile = lazy(() => import("./pages/Profile"));
const AddressBook = lazy(() => import("./pages/AddressBook"));
const Wishlist = lazy(() => import("./pages/Wishlist"));
const SearchResults = lazy(() => import("./pages/SearchResults"));
const Compare = lazy(() => import("./pages/Compare"));
const CategoryProducts = lazy(() => import("./pages/CategoryProducts"));
const OffersPage = lazy(() => import("./pages/OffersPage"));
const AboutUs = lazy(() => import("./pages/AboutUs"));
const RefundPolicy = lazy(() => import("./pages/ReturnsandRefundPolicy"));

const ContactUs = lazy(() => import("./pages/ContactUs"));
const NotFound = lazy(() => import("./pages/NotFound"));
const Notifications = lazy(() => import("./pages/Notifications"));
const Loyalty = lazy(() => import("./pages/Loyalty"));
const OtpVerification = lazy(() => import("./pages/OtpVerification"));
const SellerLogin = lazy(() => import("./pages/SellerLogin"));
const SellerDashboard = lazy(() => import("./pages/SellerDashboard"));
const SellerProducts = lazy(() => import("./pages/SellerProducts"));
const SellerOrders = lazy(() => import("./pages/SellerOrders"));
const SellerInventory = lazy(() => import("./pages/SellerInventory"));
const SellerStore = lazy(() => import("./pages/SellerStore"));
const SellerTeam = lazy(() => import("./pages/SellerTeam"));
const SellerInvite = lazy(() => import("./pages/SellerInvite"));
const SellerPayouts = lazy(() => import("./pages/SellerPayouts"));
const SellerAnalytics = lazy(() => import("./pages/SellerAnalytics"));
const SellerRegistration = lazy(() => import("./pages/SellerRegistration"));
const GstInvoices = lazy(() => import("./pages/GstInvoices"));
const GstInvoiceView = lazy(() => import("./pages/GstInvoiceView"));
const CreditNoteView = lazy(() => import("./pages/CreditNoteView"));
const DebitNoteView = lazy(() => import("./pages/DebitNoteView"));
const GstCompliance = lazy(() => import("./pages/GstCompliance"));
const CustomerInvoice = lazy(() => import("./pages/CustomerInvoice"));
const ExecutiveLogin = lazy(() => import("./pages/ExecutiveLogin"));
const AdminLogin = lazy(() => import("./admin/auth/AdminLogin"));
const AdminDashboard = lazy(() => import("./admin/dashboard/AdminDashboard"));
const AdminAnalytics = lazy(() => import("./admin/analytics/AdminAnalytics"));
const ProductManagement = lazy(() => import("./admin/products/ProductManagement"));
const AddProduct = lazy(() => import("./admin/products/AddProduct"));
const AgentDrafts = lazy(() => import("./admin/products/AgentDrafts"));
const SupplierLabels = lazy(() => import("./admin/products/SupplierLabels"));
const SupplierOrders = lazy(() => import("./admin/purchases/SupplierOrders"));
const EditProduct = lazy(() => import("./admin/products/EditProduct"));
const BulkUpload = lazy(() => import("./admin/products/BulkUpload"));
const ManageVariants = lazy(() => import("./admin/products/ManageVariants"));
const ManageImages = lazy(() => import("./admin/products/ManageImages"));
const ManageDiscounts = lazy(() => import("./admin/products/ManageDiscounts"));
const AdminOrders = lazy(() => import("./admin/orders/AdminOrders"));
const AdminRefunds = lazy(() => import("./admin/orders/AdminRefunds"));
const AdminUsers = lazy(() => import("./admin/users/AdminUsers"));
const AdminCustomers = lazy(() => import("./admin/customers/AdminCustomers"));
const AdminCategories = lazy(() => import("./admin/categories/AdminCategories"));
const AdminBrands = lazy(() => import("./admin/brands/AdminBrands"));
const AdminInventory = lazy(() => import("./admin/inventory/AdminInventory"));
const AdminCoupons = lazy(() => import("./admin/coupons/AdminCoupons"));
const AdminGstRates = lazy(() => import("./admin/gst/AdminGstRates"));
const AdminSellerPayouts = lazy(() => import("./admin/payouts/AdminSellerPayouts"));
const AdminFinance = lazy(() => import("./admin/finance/AdminFinance"));
const AdminErpSync = lazy(() => import("./admin/erp/AdminErpSync"));
const AdminGstCompliance = lazy(() => import("./admin/gst/AdminGstCompliance"));
const AdminGstMasters = lazy(() => import("./admin/gst/AdminGstMasters"));
const AdminTds194o = lazy(() => import("./admin/gst/AdminTds194o"));
const AdminShipping = lazy(() => import("./admin/shipping/AdminShipping"));
const AdminReviews = lazy(() => import("./admin/reviews/AdminReviews"));
const AdminQna = lazy(() => import("./admin/qna/AdminQna"));
const AdminContent = lazy(() => import("./admin/content/AdminContent"));
const AdminNotifications = lazy(() => import("./admin/notifications/AdminNotifications"));
const AdminReports = lazy(() => import("./admin/reports/AdminReports"));
const AdminAuditDashboard = lazy(() => import("./admin/audit/AdminAuditDashboard"));
const AdminSettings = lazy(() => import("./admin/settings/AdminSettings"));
const ExecutiveDashboard = lazy(() => import("./admin/dashboard/ExecutiveDashboard"));
const ProductDashboard = lazy(() => import("./admin/dashboard/ProductDashboard"));
const InventoryDashboard = lazy(() => import("./admin/inventory/InventoryDashboard"));
const AdminWarehouses = lazy(() => import("./admin/warehouse/AdminWarehouses"));
const AdminSuppliers = lazy(() => import("./admin/suppliers/AdminSuppliers"));
const AdminPurchaseOrders = lazy(() => import("./admin/purchases/AdminPurchaseOrders"));
const AdminReturns = lazy(() => import("./admin/returns/AdminReturns"));
const BulkOperations = lazy(() => import("./admin/bulk/BulkOperations"));
const ProductApproval = lazy(() => import("./pages/super-admin/ProductApproval"));
const SellerProductWizard = lazy(() => import("./pages/SellerProductWizard"));
const ComplianceDashboard = lazy(() => import("./admin/compliance/ComplianceDashboard"));
const ProductCompliancePage = lazy(() => import("./admin/compliance/ProductCompliancePage"));
const SellerApproval = lazy(() => import("./pages/super-admin/SellerApproval"));
const SuperAdminDashboard = lazy(() => import("./pages/super-admin/SuperAdminDashboard"));
const UserManagement = lazy(() => import("./pages/super-admin/UserManagement"));
const PlatformSettings = lazy(() => import("./pages/super-admin/PlatformSettings"));
const ImpersonationPage = lazy(() => import("./pages/super-admin/ImpersonationPage"));
const PermissionsManager = lazy(() => import("./pages/super-admin/PermissionsManager"));
const AuditLogs = lazy(() => import("./pages/super-admin/AuditLogs"));
const ReturnOrder = lazy(() => import("./pages/ReturnOrder"));
const FAQ = lazy(() => import("./pages/HelpCenter"));
const HelpCenter = lazy(() => import("./pages/HelpCenter"));
const Policies = lazy(() => import("./pages/Policies"));
const DeleteAccount = lazy(() => import("./pages/DeleteAccount"));
const MyTickets = lazy(() => import("./pages/MyTickets"));
const PaymentMethods = lazy(() => import("./pages/PaymentMethods"));
const AdminBanners = lazy(() => import("./admin/banners/AdminBanners"));
const AdminFaq = lazy(() => import("./admin/faq/AdminFaq"));
const AdminSupportTickets = lazy(() => import("./admin/support/AdminSupportTickets"));
const MessagesDesk = lazy(() => import("./pages/messages/MessagesDesk"));
const AdminInbox = lazy(() => import("./admin/support/AdminInbox"));
const AdminFeedback = lazy(() => import("./admin/support/AdminFeedback"));
const AdminNewsletter = lazy(() => import("./admin/newsletter/AdminNewsletter"));
const AdminLoyalty = lazy(() => import("./admin/loyalty/AdminLoyalty"));
const StockMovements = lazy(() => import("./admin/inventory/StockMovements"));
const AdminAddresses = lazy(() => import("./admin/addresses/AdminAddresses"));

function App() {
  useTranslation(); // re-render the page-level meta tags when the language changes
  return (
    <HelmetProvider>
    <BrowserRouter>
      <AuthProvider>
        <WishlistProvider>
        <ConfirmProvider>
        <PageViewTracker />
        <Helmet>
          <title>{i18n.t("msgs.appTitle")}</title>
          <meta name="description" content={i18n.t("msgs.appDesc")} />
          <meta property="og:title" content="Cauvery Store" />
          <meta property="og:description" content={i18n.t("msgs.appOgDesc")} />
          <meta property="og:type" content="website" />
          <meta property="og:image" content="https://cauverystore.in/logo512.png" />
          <meta name="twitter:card" content="summary_large_image" />
        </Helmet>
        <script type="application/ld+json" dangerouslySetInnerHTML={{__html: JSON.stringify({
          "@context": "https://schema.org",
          "@graph": [
            {
              // OnlineStore, not Store: Store describes a physical shop with a street address.
              "@type": "OnlineStore",
              "@id": "https://cauverystore.in/#organization",
              "name": "Cauvery Store",
              "url": "https://cauverystore.in/",
              "logo": "https://cauverystore.in/logo512.png",
              "sameAs": ["https://www.facebook.com/cauverystore.in", "https://www.instagram.com/cauverystore.in/", "https://www.youtube.com/@cauverystore", "https://www.google.com/maps?cid=16006322551289153419"],
              "description": "Online marketplace based in Coimbatore, India. Pay by UPI, card, net banking or wallet.",
              "address": { "@type": "PostalAddress", "addressLocality": "Coimbatore", "addressRegion": "Tamil Nadu", "addressCountry": "IN" },
              // The marketplace default; a product page states its own when the seller's differs.
              "hasMerchantReturnPolicy": {
                "@type": "MerchantReturnPolicy",
                "applicableCountry": "IN",
                "returnPolicyCategory": "https://schema.org/MerchantReturnFiniteReturnWindow",
                "merchantReturnDays": 7,
                "returnMethod": "https://schema.org/ReturnByMail",
                "returnFees": "https://schema.org/ReturnFeesCustomerResponsibility",
                "itemDefectReturnFees": "https://schema.org/FreeReturn",
                "merchantReturnLink": "https://cauverystore.in/refund-policy"
              },
              "contactPoint": {
                "@type": "ContactPoint",
                "contactType": "customer support",
                "email": "support@cauverystore.in",
                "areaServed": "IN"
              }
            },
            {
              "@type": "WebSite",
              "@id": "https://cauverystore.in/#website",
              "name": "Cauvery Store",
              "url": "https://cauverystore.in/",
              "publisher": { "@id": "https://cauverystore.in/#organization" }
            }
          ]
        })}} />
        <ImpersonationBanner />
        <PasswordExpiryBanner />
        <ChatWidget />
        <CookieBanner />
        <Suspense fallback={<div style={{ display: "flex", justifyContent: "center", alignItems: "center", minHeight: "60vh", color: "#94a3b8", fontSize: "0.95rem" }}>{i18n.t("msgs.loadingPage")}</div>}>
        <LangRoutes>
        <Routes>
          <Route element={<CustomerLayout />}>
            <Route path="/" element={<Home />} />
            <Route path="/products" element={<ProductList />} />
            <Route path="/product/:id" element={<ProductDetails />} />
            <Route path="/search" element={<SearchResults />} />
            <Route path="/category/:category" element={<CategoryProducts />} />
            <Route path="/offers" element={<OffersPage />} />
            <Route path="/offers/:offerId" element={<OffersPage />} />
            <Route path="/compare" element={<Compare />} />
            <Route path="/about" element={<AboutUs />} />
            <Route path="/help" element={<HelpCenter />} />
            <Route path="/policies" element={<Policies />} />
            <Route path="/privacy-policy" element={<Policies tab="privacy" />} />
            <Route path="/terms-and-conditions" element={<Policies tab="terms" />} />
            <Route path="/shipping-policy" element={<Policies tab="shipping" />} />
            <Route path="/refund-policy" element={<RefundPolicy />} />
            <Route path="/delete-account" element={<DeleteAccount />} />
            <Route path="/contact" element={<ContactUs />} />
            <Route path="/login" element={<Login />} />
            <Route path="/register" element={<Register />} />
            {/* Team invitations: open to anyone with the link, before they are a seller. */}
            <Route path="/seller/invite" element={<SellerInvite />} />
            <Route path="/complete-profile" element={<ProtectedRoute><CompleteProfile /></ProtectedRoute>} />
            <Route path="/forgot-password" element={<ForgotPassword />} />
            <Route path="/reset-password" element={<ResetPasswordLink />} />
            <Route path="/logout" element={<Logout />} />
            <Route path="/unauthorized" element={<Unauthorized />} />
            <Route path="/otp-verify" element={<OtpVerification />} />
            <Route path="/executive/login" element={<ExecutiveLogin />} />
            <Route path="/seller/login" element={<SellerLogin />} />
            <Route path="/profile" element={<ProtectedRoute><Profile /></ProtectedRoute>} />
            <Route path="/address" element={<ProtectedRoute><AddressBook /></ProtectedRoute>} />
            <Route path="/wishlist" element={<ProtectedRoute><Wishlist /></ProtectedRoute>} />
            <Route path="/cart" element={<ProtectedRoute><Cart /></ProtectedRoute>} />
            <Route path="/checkout" element={<ProtectedRoute><Checkout /></ProtectedRoute>} />
            <Route path="/orders" element={<ProtectedRoute><Orders /></ProtectedRoute>} />
            <Route path="/orders/:id" element={<ProtectedRoute><OrderDetail /></ProtectedRoute>} />
            <Route path="/orders/:id/return" element={<ProtectedRoute><ReturnOrder /></ProtectedRoute>} />
            <Route path="/orders/:orderId/invoice" element={<ProtectedRoute><CustomerInvoice /></ProtectedRoute>} />
            <Route path="/order-success" element={<ProtectedRoute><OrderSuccess /></ProtectedRoute>} />
            <Route path="/notifications" element={<ProtectedRoute><Notifications /></ProtectedRoute>} />
            <Route path="/loyalty" element={<ProtectedRoute><Loyalty /></ProtectedRoute>} />
            <Route path="/faq" element={<FAQ />} />
            <Route path="/support-tickets" element={<ProtectedRoute><MyTickets /></ProtectedRoute>} />
            <Route path="/payment-methods" element={<ProtectedRoute><PaymentMethods /></ProtectedRoute>} />
            <Route path="/seller/register" element={<SellerRegistration />} />
          </Route>

          {/* Seller Centre gets its own shell (sidebar + header) rather than the storefront
              chrome - without it these pages had no way to reach each other at all. */}
          <Route path="/seller" element={<ProtectedRoute requiredRole={['SELLER','ADMIN','SUPER_ADMIN']}><SellerLayout /></ProtectedRoute>}>
            <Route path="dashboard" element={<SellerDashboard />} />
            <Route path="products" element={<SellerProducts />} />
            <Route path="products/add" element={<AddProduct />} />
            <Route path="products/wizard" element={<SellerProductWizard />} />
            <Route path="products/wizard/:id" element={<SellerProductWizard />} />
            <Route path="products/edit/:id" element={<EditProduct />} />
            <Route path="products/bulk-upload" element={<BulkUpload />} />
            <Route path="inventory" element={<SellerInventory />} />
            <Route path="orders" element={<SellerOrders />} />
            <Route path="store" element={<SellerStore />} />
            <Route path="team" element={<SellerTeam />} />
            <Route path="payouts" element={<SellerPayouts />} />
            <Route path="analytics" element={<SellerAnalytics />} />
            <Route path="gst-invoices" element={<GstInvoices />} />
            <Route path="gst-invoices/view/:id" element={<GstInvoiceView />} />
            <Route path="gst-invoices/credit-note/:id" element={<CreditNoteView />} />
            <Route path="gst-invoices/debit-note/:id" element={<DebitNoteView />} />
            <Route path="gst-compliance" element={<GstCompliance />} />
          </Route>

          <Route path="/messages-desk" element={<ProtectedRoute requiredRole={["ADMIN","SUPER_ADMIN"]}><MessagesDesk /></ProtectedRoute>} />
          <Route path="/admin/login" element={<AdminLogin />} />
          <Route path="/admin/unauthorized" element={<div style={{ padding: "3rem", textAlign: "center" }}><h2>{i18n.t("msgs.unauthorizedTitle")}</h2><p>{i18n.t("msgs.unauthorizedBody")}</p></div>} />

          <Route path="/admin" element={<ProtectedRoute requiredRole={['ADMIN','EXECUTIVE','SUPER_ADMIN']}><AdminLayout /></ProtectedRoute>}>
            <Route index element={<AdminDashboard />} />
            <Route path="dashboard" element={<AdminDashboard />} />
            <Route path="products" element={<ProductManagement />} />
            <Route path="products/add" element={<AddProduct />} />
            <Route path="products/edit/:id" element={<EditProduct />} />
            <Route path="products/bulk-upload" element={<BulkUpload />} />
            <Route path="products/:id/variants" element={<ManageVariants />} />
            <Route path="products/:id/images" element={<ManageImages />} />
            <Route path="products/:id/discounts" element={<ManageDiscounts />} />
            <Route path="products/:id/compliance" element={<ProductCompliancePage />} />
            <Route path="product-compliance" element={<ComplianceDashboard />} />
            <Route path="agent-drafts" element={<AgentDrafts />} />
            <Route path="supplier-labels" element={<SupplierLabels />} />
            <Route path="supplier-orders" element={<SupplierOrders />} />
            <Route path="orders" element={<AdminOrders />} />
            <Route path="refunds" element={<AdminRefunds />} />
            <Route path="seller-payouts" element={<AdminSellerPayouts />} />
            <Route path="finance" element={<AdminFinance />} />
            <Route path="erp-sync" element={<AdminErpSync />} />
            <Route path="users" element={<AdminUsers />} />
            <Route path="categories" element={<AdminCategories />} />
            <Route path="inventory" element={<AdminInventory />} />
            <Route path="analytics" element={<AdminAnalytics />} />
            <Route path="customers" element={<AdminCustomers />} />
            <Route path="brands" element={<AdminBrands />} />
            <Route path="coupons" element={<AdminCoupons />} />
            <Route path="gst-rates" element={<AdminGstRates />} />
            <Route path="gst-compliance" element={<AdminGstCompliance />} />
            <Route path="gst-masters" element={<AdminGstMasters />} />
            <Route path="tds-194o" element={<AdminTds194o />} />
            <Route path="shipping" element={<AdminShipping />} />
            <Route path="reviews" element={<AdminReviews />} />
            <Route path="content" element={<AdminContent />} />
            <Route path="notifications" element={<AdminNotifications />} />
            <Route path="reports" element={<AdminReports />} />
            <Route path="qna" element={<AdminQna />} />
            <Route path="executive-dashboard" element={<ExecutiveDashboard />} />
            <Route path="product-approvals" element={<ProductApproval />} />
            <Route path="seller-approvals" element={<SellerApproval />} />
            <Route path="audit" element={<AdminAuditDashboard />} />
            <Route path="settings" element={<AdminSettings />} />
            <Route path="product-dashboard" element={<ProductDashboard />} />
            <Route path="inventory-dashboard" element={<InventoryDashboard />} />
            <Route path="warehouses" element={<AdminWarehouses />} />
            <Route path="suppliers" element={<AdminSuppliers />} />
            <Route path="purchase-orders" element={<AdminPurchaseOrders />} />
            <Route path="returns" element={<AdminReturns />} />
            <Route path="bulk-operations" element={<BulkOperations />} />
            <Route path="banners" element={<AdminBanners />} />
            <Route path="faq" element={<AdminFaq />} />
            <Route path="support-tickets" element={<AdminSupportTickets />} />
            <Route path="inbox" element={<AdminInbox />} />
            <Route path="feedback" element={<AdminFeedback />} />
            <Route path="newsletter" element={<AdminNewsletter />} />
            <Route path="loyalty" element={<AdminLoyalty />} />
            <Route path="stock-movements" element={<StockMovements />} />
            <Route path="addresses" element={<AdminAddresses />} />
          </Route>

          <Route path="/super-admin" element={<ProtectedRoute requiredRole={['SUPER_ADMIN']}><SuperAdminLayout /></ProtectedRoute>}>
            <Route index element={<SuperAdminDashboard />} />
            <Route path="dashboard" element={<SuperAdminDashboard />} />
            <Route path="users" element={<UserManagement />} />
            <Route path="settings" element={<PlatformSettings />} />
            <Route path="impersonate" element={<ImpersonationPage />} />
            <Route path="permissions" element={<PermissionsManager />} />
            <Route path="audit-logs" element={<AuditLogs />} />
          </Route>

          <Route path="*" element={<NotFound />} />
        </Routes>
        </LangRoutes>
        </Suspense>
        {/* Last, so that on phones the button sits at the end of the page. */}
        <FeedbackTab />
        </ConfirmProvider>
        </WishlistProvider>
      </AuthProvider>
    </BrowserRouter>
    </HelmetProvider>
  );
}

export default App;
