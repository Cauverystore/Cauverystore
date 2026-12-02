import React, { useState, useEffect, useCallback } from "react";
import { useNavigate, Link } from "react-router-dom";
import { Helmet } from "react-helmet-async";
import { Building2, ShieldCheck, Landmark, UploadCloud, FileText, CheckSquare, ChevronLeft, ChevronRight, Check, AlertTriangle, Upload, Info, ExternalLink, X, Clock, BadgeCheck, BadgeX } from "lucide-react";
import api from "../api/axios";
import { trackSellerRegisterStarted, trackSellerRegisterCompleted } from "../utils/analytics";
import { useAuth } from "../context/AuthContext";
import "../styles/sellerRegistration.css";
import useAltText from "../hooks/useAltText";

const STEPS = [
  { id: 1, label: "Business", icon: Building2 },
  { id: 2, label: "Tax & ID", icon: ShieldCheck },
  { id: 3, label: "Bank", icon: Landmark },
  { id: 4, label: "Documents", icon: UploadCloud },
  { id: 5, label: "Compliance", icon: CheckSquare },
  { id: 6, label: "Review", icon: FileText },
];

// The legal constitution. This used to be offered as "Business Type", which now means how the
// seller trades - the two are different questions and were merged by accident.
const CONSTITUTIONS = ["Sole Proprietorship", "Partnership", "Limited Liability Partnership (LLP)", "Private Limited Company", "Public Limited Company", "One Person Company", "Other"];
// Business types and categories come from the API rather than being listed here, so the
// dropdown cannot drift from what the backend will accept and leave a seller picking a value
// that is rejected on save. These are only the fallback if that call fails.
// Shown to visitors who are not logged in (and to search engines), one line per step above.
const SIGNED_OUT_STEPS = [
  { title: "Business details", text: "Your business name, contact person, email and phone, legal type and product category." },
  { title: "Tax and ID", text: "Your GSTIN and PAN. You can verify the GSTIN online on the same step." },
  { title: "Bank account", text: "The account your payouts go to. You can verify it on the same step." },
  { title: "Documents", text: "Upload the documents listed below, plus any licence your products need." },
  { title: "Compliance", text: "Complete the compliance checklist and accept the seller agreements." },
  { title: "Review", text: "Check your details and submit the application." },
];

const FALLBACK_BUSINESS_TYPES =["Retail", "Wholesale", "Distributor", "Service", "Manufacturing", "Others"];

const DOCUMENT_TYPES = [
  { type: "GST_CERTIFICATE", name: "GST Certificate", required: true, info: "Issued by GST Department. Required for all registered businesses." },
  { type: "PAN_CARD", name: "PAN Card", required: true, info: "Permanent Account Number card issued by Income Tax Department." },
  { type: "BUSINESS_REGISTRATION", name: "Business Registration Certificate", required: true, info: "Certificate of Incorporation, Partnership Deed, or Proprietorship declaration." },
  { type: "FSSAI_LICENSE", name: "FSSAI License", required: false, info: "Mandatory for food products. Issued by FSSAI." },
  { type: "BIS_ISI_CERTIFICATION", name: "BIS/ISI Certification", required: false, info: "Mandatory for electronics and appliances." },
  { type: "DRUG_LICENSE", name: "Drug License", required: false, info: "Required for pharmaceuticals, cosmetics, health supplements." },
  { type: "TRADEMARK", name: "Trademark Certificate", required: false, info: "For branded products to protect intellectual property." },
  { type: "IEC_CODE", name: "Import/Export Code", required: false, info: "Required if importing goods for resale." },
  { type: "MSME_CERTIFICATE", name: "MSME/Udyam Certificate", required: false, info: "For small & medium enterprises. Optional but provides benefits." },
  { type: "ADHAAR_VERIFICATION", name: "Aadhaar Card", required: false, info: "For individual sellers / proprietorship KYC verification." },
];

const AGREEMENTS = [
  { id: "terms", label: "Seller Terms & Conditions", text: "I have read and agree to the Seller Terms & Conditions governing the marketplace." },
  { id: "compliance", label: "Marketplace Compliance Agreement", text: "I agree to comply with all marketplace rules, policies, and compliance requirements." },
  { id: "refund", label: "Return & Refund Policy", text: "I accept the Return & Refund Policy and will process returns/refunds as per the defined timelines." },
  { id: "privacy", label: "Data Privacy & Consumer Protection", text: "I agree to handle customer data responsibly and comply with Consumer Protection Act 2019 and IT Act 2000." },
];

const SellerRegistration = () => {
  const altText = useAltText();
  const navigate = useNavigate();
  const { isAuthenticated } = useAuth();
  const [step, setStep] = useState(0);
  const [maxStep, setMaxStep] = useState(0);
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [status, setStatus] = useState("NOT_STARTED");
  const [error, setError] = useState("");
  const [form, setForm] = useState({
    businessName: "", contactPerson: "", businessEmail: "", businessPhone: "",
    businessAddress: "", city: "", state: "", pincode: "", businessType: "Sole Proprietorship",
    businessCategory: "", booksBeginningDate: "", signatureImageUrl: "", authorisedSignatory: "",
    constitutionOfBusiness: "Sole Proprietorship",
    website: "", productCategories: "", socialMediaLinks: "",
    gstin: "", panNumber: "", aadhaarNumber: "",
    bankAccountName: "", bankAccountNumber: "", bankIfsc: "", bankName: "", bankBranch: "",
  });
  const [documents, setDocuments] = useState({});
  const [agreements, setAgreements] = useState({});
  const [compliance, setCompliance] = useState([]);
  const [regData, setRegData] = useState(null);
  const [verifyingGstin, setVerifyingGstin] = useState(false);
  const [verifyingBank, setVerifyingBank] = useState(false);
  const [gstinResult, setGstinResult] = useState(null);
  const [bankResult, setBankResult] = useState(null);

  useEffect(() => {
    api.get("/api/seller-registration/status").then((r) => {
      if (r.data.registered) {
        setRegData(r.data.registration);
        setStep(r.data.step || 1);
        setMaxStep(r.data.step || 1);
        setStatus(r.data.status);
        if (r.data.registration) {
          const reg = r.data.registration;
          setForm((prev) => ({
            ...prev,
            businessName: reg.businessName || prev.businessName,
            contactPerson: reg.contactPerson || prev.contactPerson,
            businessEmail: reg.businessEmail || prev.businessEmail,
            businessPhone: reg.businessPhone || prev.businessPhone,
            businessAddress: reg.businessAddress || prev.businessAddress,
            city: reg.city || prev.city,
            state: reg.state || prev.state,
            pincode: reg.pincode || prev.pincode,
            businessType: reg.businessType || prev.businessType,
            businessCategory: reg.businessCategory || prev.businessCategory,
            constitutionOfBusiness: reg.constitutionOfBusiness || prev.constitutionOfBusiness,
            booksBeginningDate: reg.booksBeginningDate || prev.booksBeginningDate,
            signatureImageUrl: reg.signatureImageUrl || prev.signatureImageUrl,
            authorisedSignatory: reg.authorisedSignatory || prev.authorisedSignatory,
            website: reg.website || prev.website,
            productCategories: reg.productCategories || prev.productCategories,
            socialMediaLinks: reg.socialMediaLinks || prev.socialMediaLinks,
            gstin: reg.gstin || prev.gstin,
            panNumber: reg.panNumber || prev.panNumber,
            aadhaarNumber: reg.aadhaarNumber || prev.aadhaarNumber,
            bankAccountName: reg.bankAccountName || prev.bankAccountName,
            // The saved number never comes back from the server; only a masked copy does (savedAccount).
            bankAccountNumber: prev.bankAccountNumber,
            bankIfsc: reg.bankIfsc || prev.bankIfsc,
            bankName: reg.bankName || prev.bankName,
            bankBranch: reg.bankBranch || prev.bankBranch,
          }));
        }
        if (r.data.documents) {
          const docMap = {};
          r.data.documents.forEach((d) => { docMap[d.documentType] = d; });
          setDocuments(docMap);
        }
        if (r.data.compliance) setCompliance(r.data.compliance);
      } else {
        api.post("/api/seller-registration/start").then((s) => {
          trackSellerRegisterStarted();
          setRegData(s.data.registration);
          setStep(s.data.step || 1);
          setMaxStep(s.data.step || 1);
          setStatus(s.data.status);
          if (s.data.compliance) setCompliance(s.data.compliance);
        }).catch(() => {});
      }
    }).catch(() => {}).finally(() => setLoading(false));
  }, []);

  const [businessTypes, setBusinessTypes] = useState(FALLBACK_BUSINESS_TYPES);
  const [businessCategories, setBusinessCategories] = useState([]);

  useEffect(() => {
    let cancelled = false;
    api.get("/api/seller-registration/business-options")
      .then((r) => {
        if (cancelled) return;
        if (r.data?.businessTypes?.length) setBusinessTypes(r.data.businessTypes);
        if (r.data?.businessCategories?.length) setBusinessCategories(r.data.businessCategories);
      })
      .catch(() => { /* the fallback list still lets registration continue */ });
    return () => { cancelled = true; };
  }, []);

  const [signatureUploading, setSignatureUploading] = useState(false);
  const [signatureError, setSignatureError] = useState("");

  const handleSignatureUpload = async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    // A signature that will not render is worse than none - it leaves an invoice looking
    // unsigned with nobody aware. Catch the obvious cases before it reaches an invoice.
    if (!file.type.startsWith("image/")) {
      setSignatureError("That is not an image. Upload a photo or scan of the signature.");
      return;
    }
    if (file.size > 2 * 1024 * 1024) {
      setSignatureError("That image is over 2 MB. A signature only needs a small, clear scan.");
      return;
    }
    setSignatureError("");
    setSignatureUploading(true);
    try {
      const fd = new FormData();
      fd.append("image", file);
      const res = await api.post("/api/uploads/upload-image", fd);
      const url = res.data?.url || res.data?.imageUrl || res.data;
      if (typeof url !== "string" || !url) throw new Error("no url returned");
      setForm((f) => ({ ...f, signatureImageUrl: url }));
    } catch {
      setSignatureError("The signature could not be uploaded. Try again, or continue and add it later.");
    } finally {
      setSignatureUploading(false);
    }
  };

  const handleChange = (field) => (e) => setForm((prev) => ({ ...prev, [field]: e.target.value }));

  const saveCurrentStep = useCallback(async (nextStep) => {
    setError("");
    const payload = { ...form, onboardingStep: step };
    const keys = Object.keys(form);
    for (const k of keys) { if (payload[k] === undefined) payload[k] = ""; }
    try {
      await api.post("/api/seller-registration/step", payload);
      setStep(nextStep);
      if (nextStep > maxStep) setMaxStep(nextStep);
    } catch (err) { setError(err.response?.data?.error || "Failed to save progress"); throw err; }
  }, [form, step, maxStep]);

  const handleNext = async () => {
    if (step === 1) {
      // Caught here as well as on submit: it is far kinder to say so on the step that asks
      // than to let someone reach the end and be turned back.
      if (!form.businessType || !form.businessCategory) {
        setError("Choose a business type and category - they appear on your invoices and in GST reporting."); return;
      }
      if (!form.businessName || !form.contactPerson || !form.businessEmail || !form.businessPhone) {
        setError("Please fill in all required business fields."); return;
      }
    }
    if (step === 5) {
      const allChecked = AGREEMENTS.every((a) => agreements[a.id]);
      if (!allChecked) { setError("Please accept all agreements to proceed."); return; }
    }
    setError("");
    if (step === 6) {
      setSubmitting(true);
      try {
        await api.post("/api/seller-registration/submit");
        trackSellerRegisterCompleted();
        setStatus("SUBMITTED");
      } catch (err) { setError(err.response?.data?.error || "Failed to submit registration"); }
      finally { setSubmitting(false); }
      return;
    }
    await saveCurrentStep(step + 1);
  };

  const handlePrev = () => { if (step > 1) setStep(step - 1); };

  // What the server has on file, masked. Typing a new number replaces it.
  const savedAccount = regData?.bankAccountNumberMasked || "";

  const handleDocUpload = async (docType, docName) => {
    const input = document.createElement("input");
    input.type = "file";
    input.accept = ".pdf,.jpg,.jpeg,.png";
    input.onchange = async (e) => {
      const file = e.target.files[0];
      if (!file) return;
      if (file.size > 5 * 1024 * 1024) { setError("The file is too large. The limit is 5 MB."); return; }
      // Sent to the store's own server, which keeps it encrypted and private to you and the
      // review team - never to a public image host.
      const data = new FormData();
      data.append("file", file);
      data.append("documentType", docType);
      data.append("documentName", docName);
      try {
        await api.post("/api/seller-registration/document/upload", data);
        const statusRes = await api.get("/api/seller-registration/status");
        if (statusRes.data.documents) {
          const docMap = {};
          statusRes.data.documents.forEach((d) => { docMap[d.documentType] = d; });
          setDocuments(docMap);
        }
        if (statusRes.data.compliance) setCompliance(statusRes.data.compliance);
      } catch (err) { setError(err.response?.data?.error || "Failed to upload document. Please try again."); }
    };
    input.click();
  };

  const handleVerifyGstin = async () => {
    if (!form.gstin || form.gstin.trim().length < 15) {
      setError("Enter a valid 15-character GSTIN before verifying."); return;
    }
    setError("");
    setVerifyingGstin(true);
    setGstinResult(null);
    try {
      const res = await api.post("/api/seller-registration/verify/gstin", { gstin: form.gstin.trim() });
      setGstinResult(res.data);
      setRegData((prev) => ({ ...(prev || {}), gstinStatus: res.data.gstinStatus, gstinLegalName: res.data.legalName, gstinStateCode: res.data.stateCode }));
    } catch (err) {
      setError(err.response?.data?.error || err.response?.data?.message || "GSTIN verification failed");
    } finally {
      setVerifyingGstin(false);
    }
  };

  const handleVerifyBank = async () => {
    if ((!form.bankAccountNumber && !savedAccount) || !form.bankIfsc) {
      setError("Enter your bank account number and IFSC before verifying."); return;
    }
    setError("");
    setVerifyingBank(true);
    setBankResult(null);
    try {
      const res = await api.post("/api/seller-registration/verify/bank", {
        // An empty field means "check the number already saved"; the server uses its own copy.
        accountNumber: form.bankAccountNumber || savedAccount,
        ifsc: form.bankIfsc,
        accountName: form.bankAccountName,
      });
      setBankResult(res.data);
      setRegData((prev) => ({ ...(prev || {}), bankStatus: res.data.bankStatus }));
    } catch (err) {
      setError(err.response?.data?.error || err.response?.data?.message || "Bank verification failed");
    } finally {
      setVerifyingBank(false);
    }
  };

  const regGstinStatus = regData?.gstinStatus;
  const regBankStatus = regData?.bankStatus;

  if (loading) {
    return <div className="seller-reg-page" style={{ textAlign: "center", paddingTop: "4rem", color: "#94a3b8" }}>Loading your registration...</div>;
  }

  if (!isAuthenticated) {
    return (
      <div className="seller-reg-page">
        <Helmet>
        <title>Sell on Cauvery Store | Seller Registration</title>
        <meta name="description" content="Register your shop on Cauvery Store and sell direct to customers across India. Create an account, add your business details and list your products." />
        <link rel="canonical" href="https://cauverystore.in/seller/register" />
      </Helmet>
        <div className="seller-reg-header">
          <h1>Sell on Cauvery Store</h1>
          <p>Register your business to list products and sell to customers across India. Registration takes {STEPS.length} steps and you can stop and continue later.</p>
        </div>
        <div className="reg-success">
          <div className="reg-success-icon"><ShieldCheck size={28} color="#2563eb" /></div>
          <h2>Log in to start selling</h2>
          <p>You need a Cauvery Store account to complete seller registration. Already have one? Log in and continue your application.</p>
          <div style={{ marginTop: "1.5rem", display: "flex", gap: "0.75rem", justifyContent: "center", flexWrap: "wrap" }}>
            <button className="reg-btn reg-btn-primary" onClick={() => navigate("/login?redirect=/seller/register")}>Log In</button>
            <button className="reg-btn reg-btn-outline" onClick={() => navigate("/register")}>Create Account</button>
          </div>
        </div>
        <section className="seller-reg-guide" aria-labelledby="seller-reg-guide-title">
          <h2 id="seller-reg-guide-title">How registration works</h2>
          <ol>
            {SIGNED_OUT_STEPS.map((s) => (
              <li key={s.title}><strong>{s.title}.</strong> {s.text}</li>
            ))}
          </ol>
          <h2>Documents to keep ready</h2>
          <ul>
            {DOCUMENT_TYPES.filter((d) => d.required).map((d) => (
              <li key={d.type}><strong>{d.name}.</strong> {d.info}</li>
            ))}
          </ul>
          <p>Some products also need a licence, such as an FSSAI licence for food, BIS/ISI certification for electronics and appliances, or a drug licence for pharmaceuticals and cosmetics. You are asked for these only if your products need them.</p>
          <p>Our team reviews every application and you get an email when it is approved.</p>
        </section>
      </div>
    );
  }

  if (status === "SUBMITTED" || status === "APPROVED" || status === "REJECTED") {
    return (
      <div className="seller-reg-page">
        <Helmet><title>Registration Status | Seller | Cauvery Store</title></Helmet>
        <div className="reg-success">
          <div className="reg-success-icon">
            {status === "APPROVED" ? <Check size={28} color="#00788C" /> : status === "REJECTED" ? <X size={28} color="#dc2626" /> : <Clock size={28} color="#2563eb" />}
          </div>
          <h2>{status === "APPROVED" ? "Registration Approved!" : status === "REJECTED" ? "Registration Rejected" : "Registration Submitted!"}</h2>
          {status === "SUBMITTED" && (
            <>
              <p>Thank you for submitting your seller registration. Our team will review your application and documents. You will be notified via email once approved.</p>
              <div style={{ display: "flex", gap: "0.75rem", justifyContent: "center", flexWrap: "wrap", marginTop: "0.75rem" }}>
                {[{ label: "GSTIN", value: regData?.gstinStatus || "—" }, { label: "Bank", value: regData?.bankStatus || "—" }].map((it) => (
                  <span key={it.label} className={`reg-status-badge ${(it.value === "VERIFIED" ? "approved" : it.value === "FAILED" ? "rejected" : "").toLowerCase()}`} style={{ display: "flex", alignItems: "center", gap: "0.35rem" }}>
                    {it.label}: {it.value}
                  </span>
                ))}
              </div>
              {regData && ((regData.gstinStatus && regData.gstinStatus !== "VERIFIED") || (regData.bankStatus && regData.bankStatus !== "VERIFIED")) && (
                <p style={{ fontSize: "0.8rem", color: "#f59e0b", marginTop: "0.75rem" }}>
                  Note: GSTIN and/or bank verification is still pending. Please complete it so our team can process your approval faster.
                </p>
              )}
            </>
          )}
          {status === "APPROVED" && <p>Congratulations! Your seller account is active. You can now start listing products and selling on Cauvery Store.</p>}
          {status === "REJECTED" && (
            <>
              <p>Your registration has been rejected. Reason: {regData?.rejectionReason || "Please contact support for more details."}</p>
            </>
          )}
          <span className={`reg-status-badge ${status.toLowerCase()}`}>{status}</span>
          <div style={{ marginTop: "1.5rem", display: "flex", gap: "0.75rem", justifyContent: "center", flexWrap: "wrap" }}>
            {status === "APPROVED" && <button className="reg-btn reg-btn-success" onClick={() => navigate("/seller/dashboard")}>Go to Dashboard</button>}
            <button className="reg-btn reg-btn-outline" onClick={() => navigate("/seller/login")}>Seller Login</button>
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="seller-reg-page">
      <Helmet>
        <title>Sell on Cauvery Store | Seller Registration</title>
        <meta name="description" content="Register your shop on Cauvery Store and sell direct to customers across India. Create an account, add your business details and list your products." />
        <link rel="canonical" href="https://cauverystore.in/seller/register" />
      </Helmet>

      <div className="seller-reg-header">
        <h1>Become a Seller on Cauvery Store</h1>
        <p>Complete your registration in {STEPS.length} simple steps. Sell to customers across India.</p>
      </div>

      <div className="seller-reg-steps">
        {STEPS.map((s, idx) => {
          const stepNum = idx + 1;
          const isCompleted = stepNum < step;
          const isActive = stepNum === step;
          const isFuture = stepNum > step && stepNum > maxStep;
          return (
            <div key={s.id} className={`seller-reg-step${isCompleted ? " completed" : ""}${isActive ? " active" : ""}`}>
              <div className="reg-step-number">{isCompleted ? <Check size={14} /> : stepNum}</div>
              <span className="reg-step-label">{s.label}</span>
            </div>
          );
        })}
      </div>

      {error && <div style={{ background: "#fef2f2", border: "1px solid #fecaca", borderRadius: "8px", padding: "0.75rem 1rem", fontSize: "0.85rem", color: "#991b1b", marginBottom: "1rem", display: "flex", alignItems: "center", gap: "0.5rem" }}><AlertTriangle size={16} />{error}</div>}

      <div className="reg-form-card">
        {step === 1 && (
          <>
            <h2>Business Profile</h2>
            <p className="reg-form-subtitle">Tell us about your business so we can set up your seller account.</p>
            <div className="reg-form-grid">
              <div className="reg-field full"><label>Business Name <span className="required">*</span></label><input value={form.businessName} onChange={handleChange("businessName")} placeholder="Your registered business name" /></div>
              <div className="reg-field"><label>Contact Person <span className="required">*</span></label><input value={form.contactPerson} onChange={handleChange("contactPerson")} /></div>
              <div className="reg-field"><label>Business Type <span className="required">*</span></label><select value={form.businessType} onChange={handleChange("businessType")}><option value="">Select business type</option>{businessTypes.map((t) => <option key={t} value={t}>{t}</option>)}</select></div>
              <div className="reg-field"><label>Constitution of Business</label><select value={form.constitutionOfBusiness} onChange={handleChange("constitutionOfBusiness")}>{CONSTITUTIONS.map((t) => <option key={t} value={t}>{t}</option>)}</select></div>
              <div className="reg-field"><label>Business Email <span className="required">*</span></label><input type="email" value={form.businessEmail} onChange={handleChange("businessEmail")} /></div>
              <div className="reg-field"><label>Business Phone <span className="required">*</span></label><input value={form.businessPhone} onChange={handleChange("businessPhone")} placeholder="+91 98765 43210" /></div>
              <div className="reg-field full"><label>Business Address <span className="required">*</span></label><textarea value={form.businessAddress} onChange={handleChange("businessAddress")} rows={3} /></div>
              <div className="reg-field"><label>City <span className="required">*</span></label><input value={form.city} onChange={handleChange("city")} /></div>
              <div className="reg-field"><label>State <span className="required">*</span></label><input value={form.state} onChange={handleChange("state")} /></div>
              <div className="reg-field"><label>Pincode <span className="required">*</span></label><input value={form.pincode} onChange={handleChange("pincode")} /></div>
              <div className="reg-field"><label>Website</label><input value={form.website} onChange={handleChange("website")} placeholder="https://" /></div>
              <div className="reg-field"><label>Product Categories</label><input value={form.productCategories} onChange={handleChange("productCategories")} placeholder="e.g. Electronics, Fashion, Home" /></div>
              <div className="reg-field"><label>Business Category <span className="required">*</span></label><select value={form.businessCategory} onChange={handleChange("businessCategory")}><option value="">Select business category</option>{businessCategories.map((c) => <option key={c} value={c}>{c}</option>)}</select></div>
              {/*
                An invoice cannot be dated before the books open - that would put a supply in a
                period whose return is already filed, or in no period at all. It also anchors
                the financial year the invoice numbering restarts on.
              */}
              <div className="reg-field"><label>Account Books Beginning Date</label><input type="date" value={form.booksBeginningDate} onChange={handleChange("booksBeginningDate")} /></div>
              <div className="reg-field full"><label>Social Media Links</label><input value={form.socialMediaLinks} onChange={handleChange("socialMediaLinks")} placeholder="Instagram, Facebook URLs" /></div>

              {/*
                Rule 46 requires the supplier's signature on a tax invoice. It is captured onto
                each invoice when that invoice is raised, so changing it later cannot alter
                anything already issued.
              */}
              <div className="reg-field full">
                <label>Signature</label>
                <p className="reg-field-hint">
                  Printed on your tax invoices, as the rules require. Upload a clear image of
                  the signature of whoever signs for the business.
                </p>
                {form.signatureImageUrl ? (
                  <div className="reg-signature-preview">
                    <img src={form.signatureImageUrl} alt={altText.sellerSignature()} />
                    <button type="button" onClick={() => setForm((f) => ({ ...f, signatureImageUrl: "" }))}>
                      Replace
                    </button>
                  </div>
                ) : (
                  <input type="file" accept="image/*" onChange={handleSignatureUpload} disabled={signatureUploading} />
                )}
                {signatureUploading && <p className="reg-field-hint">Uploading…</p>}
                {signatureError && <p className="reg-field-error">{signatureError}</p>}
              </div>
              <div className="reg-field full"><label>Authorised Signatory</label><input value={form.authorisedSignatory} onChange={handleChange("authorisedSignatory")} placeholder="Name printed beneath the signature" /></div>
            </div>
          </>
        )}

        {step === 2 && (
          <>
            <h2>Tax & Identity Information</h2>
            <p className="reg-form-subtitle">Provide your tax details and identity verification documents for KYC compliance.</p>
            <div className="reg-form-grid">
              <div className="reg-field">
                <label>GSTIN <span className="required">*</span>
                  <span className="reg-tooltip"><Info size={12} /><span className="reg-tooltip-text">Goods & Services Tax Identification Number. Required for taxable turnover above the threshold. Format: 22AAAAA0000A1Z5</span></span>
                </label>
                <div style={{ display: "flex", gap: "0.5rem" }}>
                  <input value={form.gstin} onChange={handleChange("gstin")} placeholder="22AAAAA0000A1Z5" maxLength={15} style={{ flex: 1 }} />
                  <button type="button" className="reg-btn reg-btn-primary" style={{ whiteSpace: "nowrap", padding: "0.5rem 0.9rem", fontSize: "0.8rem" }} onClick={handleVerifyGstin} disabled={verifyingGstin}>
                    {verifyingGstin ? "Verifying..." : "Verify GSTIN"}
                  </button>
                </div>
                {regGstinStatus && !gstinResult && (
                  <div style={{ fontSize: "0.78rem", marginTop: "0.4rem", display: "flex", alignItems: "center", gap: "0.35rem", color: regGstinStatus === "VERIFIED" ? "#00788C" : "#dc2626" }}>
                    {regGstinStatus === "VERIFIED" ? <BadgeCheck size={13} /> : <BadgeX size={13} />}
                    GSTIN {regGstinStatus === "VERIFIED" ? "verified" : "verification " + regGstinStatus.toLowerCase()}
                    {regData?.gstinLegalName && <span style={{ color: "#64748b" }}>· {regData.gstinLegalName}</span>}
                  </div>
                )}
                {gstinResult && (
                  <div style={{ fontSize: "0.78rem", marginTop: "0.4rem", padding: "0.5rem 0.6rem", borderRadius: "8px", background: gstinResult.gstinStatus === "VERIFIED" ? "#E6F6F8" : "#fef2f2", border: `1px solid ${gstinResult.gstinStatus === "VERIFIED" ? "#99DBE3" : "#fecaca"}`, color: gstinResult.gstinStatus === "VERIFIED" ? "#006475" : "#991b1b" }}>
                    <strong>{gstinResult.gstinStatus === "VERIFIED" ? "GSTIN verified successfully" : "GSTIN verification failed"}</strong>
                    {gstinResult.gstinStatus === "VERIFIED" && (
                      <div style={{ marginTop: "0.25rem" }}>
                        {gstinResult.legalName && <div>Legal name: {gstinResult.legalName}</div>}
                        {gstinResult.stateCode && <div>State code: {gstinResult.stateCode}</div>}
                        {gstinResult.verificationRef && <div style={{ color: "#64748b" }}>Ref: {gstinResult.verificationRef}</div>}
                      </div>
                    )}
                  </div>
                )}
              </div>
              <div className="reg-field">
                <label>PAN Number <span className="required">*</span>
                  <span className="reg-tooltip"><Info size={12} /><span className="reg-tooltip-text">Permanent Account Number. Mandatory for tax compliance and KYC. Format: AAAAA9999A</span></span>
                </label>
                <input value={form.panNumber} onChange={handleChange("panNumber")} placeholder="AAAAA9999A" maxLength={10} style={{ textTransform: "uppercase" }} />
              </div>
              <div className="reg-field">
                <label>Aadhaar Number
                  <span className="reg-tooltip"><Info size={12} /><span className="reg-tooltip-text">For individual sellers and proprietorships. We keep only the last 4 digits; the full number is not stored.</span></span>
                </label>
                <input value={form.aadhaarNumber} onChange={handleChange("aadhaarNumber")} placeholder="1234 5678 9012" maxLength={14} />
                <small style={{ fontSize: "0.72rem", color: "#64748b" }}>Only the last 4 digits are kept.</small>
              </div>
            </div>
          </>
        )}

        {step === 3 && (
          <>
            <h2>Bank Account Details</h2>
            <p className="reg-form-subtitle">Enter your bank account information for payouts and settlements.</p>
            <div className="reg-form-grid">
              <div className="reg-field full"><label>Account Holder Name <span className="required">*</span></label><input value={form.bankAccountName} onChange={handleChange("bankAccountName")} placeholder="As per bank records" /></div>
              <div className="reg-field"><label>Account Number <span className="required">*</span></label><input value={form.bankAccountNumber} onChange={handleChange("bankAccountNumber")} type="password" placeholder={savedAccount ? `Saved: ${savedAccount} (type to change)` : "Enter account number"} /></div>
              <div className="reg-field"><label>Confirm Account Number <span className="required">*</span></label><input onChange={(e) => { if (e.target.value !== form.bankAccountNumber) setError("Account numbers do not match"); else setError(""); }} type="password" placeholder="Re-enter account number" /></div>
              <div className="reg-field"><label>IFSC Code <span className="required">*</span></label><input value={form.bankIfsc} onChange={handleChange("bankIfsc")} placeholder="SBIN0001234" maxLength={11} style={{ textTransform: "uppercase" }} /></div>
              <div className="reg-field"><label>Bank Name <span className="required">*</span></label><input value={form.bankName} onChange={handleChange("bankName")} /></div>
              <div className="reg-field"><label>Branch <span className="required">*</span></label><input value={form.bankBranch} onChange={handleChange("bankBranch")} /></div>
              <div className="reg-field full">
                <button type="button" className="reg-btn reg-btn-primary" style={{ width: "100%", justifyContent: "center" }} onClick={handleVerifyBank} disabled={verifyingBank}>
                  {verifyingBank ? "Verifying bank account..." : "Verify Bank Account"}
                </button>
                {regBankStatus && !bankResult && (
                  <div style={{ fontSize: "0.78rem", marginTop: "0.4rem", display: "flex", alignItems: "center", gap: "0.35rem", color: regBankStatus === "VERIFIED" ? "#00788C" : "#dc2626" }}>
                    {regBankStatus === "VERIFIED" ? <BadgeCheck size={13} /> : <BadgeX size={13} />}
                    Bank account {regBankStatus === "VERIFIED" ? "verified" : "verification " + regBankStatus.toLowerCase()}
                  </div>
                )}
                {bankResult && (
                  <div style={{ fontSize: "0.78rem", marginTop: "0.4rem", padding: "0.5rem 0.6rem", borderRadius: "8px", background: bankResult.bankStatus === "VERIFIED" ? "#E6F6F8" : "#fef2f2", border: `1px solid ${bankResult.bankStatus === "VERIFIED" ? "#99DBE3" : "#fecaca"}`, color: bankResult.bankStatus === "VERIFIED" ? "#006475" : "#991b1b" }}>
                    <strong>{bankResult.bankStatus === "VERIFIED" ? "Bank account verified successfully" : "Bank account verification failed"}</strong>
                    {bankResult.bankStatus === "VERIFIED" && bankResult.reference && <div style={{ marginTop: "0.25rem", color: "#64748b" }}>Ref: {bankResult.reference}</div>}
                  </div>
                )}
              </div>
            </div>
          </>
        )}

        {step === 4 && (
          <>
            <h2>Document Upload</h2>
            <p className="reg-form-subtitle">Upload required documents for verification. Supported formats: PDF, JPG, PNG (max 10MB each).</p>
            <div className="reg-doc-grid">
              {DOCUMENT_TYPES.map((dt) => {
                const doc = documents[dt.type];
                const isUploaded = !!doc;
                const isVerified = doc?.status === "VERIFIED";
                const isRejected = doc?.status === "REJECTED";
                return (
                  <div key={dt.type} className={`reg-doc-card${isVerified ? " uploaded" : ""}${isRejected ? " rejected" : ""}`}>
                    <div className="reg-doc-icon">{isVerified ? <Check size={24} /> : <Upload size={24} />}</div>
                    <h4>{dt.name}</h4>
                    <p>
                      {dt.required ? "Required" : "Optional"}
                      <span className="reg-tooltip" style={{ marginLeft: "4px" }}>
                        <Info size={11} />
                        <span className="reg-tooltip-text">{dt.info}</span>
                      </span>
                    </p>
                    {isUploaded && (
                      <span className={`reg-doc-status ${doc.status.toLowerCase()}`}>
                        {doc.status === "VERIFIED" ? "Verified" : doc.status === "REJECTED" ? "Rejected" : "Pending"}
                      </span>
                    )}
                    {isRejected && doc.rejectionReason && <p style={{ fontSize: "0.72rem", color: "#dc2626", marginTop: "4px" }}>{doc.rejectionReason}</p>}
                    <button className="reg-btn reg-btn-primary" style={{ marginTop: "0.75rem", padding: "0.4rem 1rem", fontSize: "0.8rem" }} onClick={() => handleDocUpload(dt.type, dt.name)}>
                      {isUploaded ? "Re-upload" : "Upload"}
                    </button>
                  </div>
                );
              })}
            </div>
          </>
        )}

        {step === 5 && (
          <>
            <h2>Compliance & Agreements</h2>
            <p className="reg-form-subtitle">Complete the compliance checklist and accept the legal agreements to proceed.</p>

            <h3 style={{ fontSize: "0.95rem", fontWeight: 600, color: "#0f172a", margin: "0 0 0.75rem" }}>Compliance Requirements</h3>
            <div className="reg-compliance-list">
              {compliance.map((c) => (
                <div key={c.id || c.requirementType} className={`reg-compliance-item${c.isCompleted ? " completed" : ""}`}>
                  <div className={`reg-compliance-icon${c.isCompleted ? " completed" : " pending"}${c.isMandatory ? " mandatory" : ""}`}>
                    {c.isCompleted ? <Check size={12} /> : <AlertTriangle size={12} />}
                  </div>
                  <div className="reg-compliance-info">
                    <h4>{c.requirementName}</h4>
                    <p>{c.description}</p>
                  </div>
                  {c.isMandatory && <span style={{ fontSize: "0.7rem", color: "#f59e0b", fontWeight: 600, flexShrink: 0 }}>MANDATORY</span>}
                  {c.isCompleted && <Check size={16} color="#00788C" style={{ flexShrink: 0 }} />}
                </div>
              ))}
            </div>

            <h3 style={{ fontSize: "0.95rem", fontWeight: 600, color: "#0f172a", margin: "1.5rem 0 0.75rem" }}>Legal Agreements</h3>
            <div className="reg-agreements">
              {AGREEMENTS.map((a) => (
                <div key={a.id} className="reg-agreement-check" onClick={() => setAgreements((prev) => ({ ...prev, [a.id]: !prev[a.id] }))}>
                  <input type="checkbox" checked={!!agreements[a.id]} onChange={() => {}} />
                  <label><strong>{a.label}:</strong> {a.text}</label>
                </div>
              ))}
            </div>
          </>
        )}

        {step === 6 && (
          <>
            <h2>Review & Submit</h2>
            <p className="reg-form-subtitle">Please review your information before submitting. You can go back to edit any section.</p>
            <div style={{ marginBottom: "1.5rem" }}>
              <h3 style={{ fontSize: "0.95rem", fontWeight: 600, color: "#0f172a", marginBottom: "0.5rem" }}>Business Profile</h3>
              <div className="reg-review-grid">
                <div className="reg-review-item"><p className="reg-review-label">Business Name</p><p className="reg-review-value">{form.businessName || "-"}</p></div>
                <div className="reg-review-item"><p className="reg-review-label">Business Type</p><p className="reg-review-value">{form.businessType}</p></div>
                <div className="reg-review-item"><p className="reg-review-label">Contact Person</p><p className="reg-review-value">{form.contactPerson || "-"}</p></div>
                <div className="reg-review-item"><p className="reg-review-label">Email / Phone</p><p className="reg-review-value">{form.businessEmail} / {form.businessPhone}</p></div>
                <div className="reg-review-item full"><p className="reg-review-label">Address</p><p className="reg-review-value">{form.businessAddress}, {form.city}, {form.state} - {form.pincode}</p></div>
              </div>
            </div>
            <div style={{ marginBottom: "1.5rem" }}>
              <h3 style={{ fontSize: "0.95rem", fontWeight: 600, color: "#0f172a", marginBottom: "0.5rem" }}>Tax & Identity</h3>
              <div className="reg-review-grid">
                <div className="reg-review-item"><p className="reg-review-label">GSTIN</p><p className="reg-review-value">{form.gstin || "-"}</p></div>
                <div className="reg-review-item"><p className="reg-review-label">PAN</p><p className="reg-review-value">{form.panNumber || "-"}</p></div>
                <div className="reg-review-item"><p className="reg-review-label">Aadhaar</p><p className="reg-review-value">{form.aadhaarNumber || "-"}</p></div>
              </div>
            </div>
            <div style={{ marginBottom: "1.5rem" }}>
              <h3 style={{ fontSize: "0.95rem", fontWeight: 600, color: "#0f172a", marginBottom: "0.5rem" }}>Bank Details</h3>
              <div className="reg-review-grid">
                <div className="reg-review-item"><p className="reg-review-label">Account Holder</p><p className="reg-review-value">{form.bankAccountName || "-"}</p></div>
                <div className="reg-review-item"><p className="reg-review-label">Bank / IFSC</p><p className="reg-review-value">{form.bankName} / {form.bankIfsc}</p></div>
                <div className="reg-review-item"><p className="reg-review-label">Account No.</p><p className="reg-review-value">{form.bankAccountNumber ? "X".repeat(Math.max(0, form.bankAccountNumber.length - 4)) + form.bankAccountNumber.slice(-4) : savedAccount || "-"}</p></div>
                <div className="reg-review-item"><p className="reg-review-label">Branch</p><p className="reg-review-value">{form.bankBranch || "-"}</p></div>
              </div>
            </div>
          </>
        )}
      </div>

      <div className="reg-actions">
        <button className="reg-btn reg-btn-secondary" onClick={handlePrev} disabled={step <= 1}><ChevronLeft size={16} /> Back</button>
        {step < 6 ? (
          <button className="reg-btn reg-btn-primary" onClick={handleNext}>Next <ChevronRight size={16} /></button>
        ) : (
          <button className="reg-btn reg-btn-success" onClick={handleNext} disabled={submitting}>
            {submitting ? "Submitting..." : <><Check size={16} /> Submit Registration</>}
          </button>
        )}
      </div>
    </div>
  );
};
export default SellerRegistration;
