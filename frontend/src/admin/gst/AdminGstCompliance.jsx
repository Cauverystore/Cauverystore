import React, { useState, useEffect, useCallback } from "react";
import api from "../../api/axios";
import { promptText } from "../../components/ConfirmDialog";
import GstRuleUpdates from "./GstRuleUpdates";

const card = { background: "#fff", border: "1px solid #e5e7eb", borderRadius: 10, padding: "1.25rem" };
const inp = { width: "100%", padding: "0.5rem", border: "1px solid #d1d5db", borderRadius: 6, fontSize: "0.85rem" };
const lbl = { fontSize: "0.8rem", fontWeight: 500, display: "block", marginBottom: 4 };
const hint = { fontSize: "0.75rem", color: "#6b7280", marginTop: 3 };
const btn = { padding: "0.5rem 1rem", border: "none", borderRadius: 6, cursor: "pointer", fontSize: "0.85rem", fontWeight: 500 };

/**
 * The marketplace's own tax registration, and whether the store can charge correct tax today.
 *
 * There is no fallback rate any more: a product whose rate cannot be determined refuses to
 * sell. That is the right behaviour and it is also unforgiving, so this screen exists to show
 * the seller exactly what would fail before a customer meets it at checkout.
 */
const AdminGstCompliance = () => {
  const [readiness, setReadiness] = useState(null);
  const [config, setConfig] = useState(null);
  const [form, setForm] = useState({});
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [verifying, setVerifying] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const [r, c] = await Promise.all([
        api.get("/api/admin/gst/readiness"),
        api.get("/api/gst/configurations").catch(() => ({ data: [] })),
      ]);
      setReadiness(r.data);
      const existing = Array.isArray(c.data) ? c.data[0] : c.data?.configurations?.[0];
      setConfig(existing || null);
      setForm(existing || {});
      setError("");
    } catch {
      setError("Could not load the compliance status.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  const change = (e) => setForm({ ...form, [e.target.name]: e.target.value });

  // The server watches CBIC's rate lists every morning, but only a person can say they have
  // read a notification and that the rates charged match it. This records that named, dated check.
  const confirmRatesCurrent = async () => {
    const note = await promptText(
      "Confirm the GST rates are current.\n\n" +
      "Check taxinformation.cbic.gov.in for any Central Tax (Rate) notification issued since " +
      (readiness?.rateFreshness?.newestNotification || "the ones applied") + ".\n\n" +
      "Anything to note about the check?");
    if (note === null) return;
    setVerifying(true);
    setError("");
    try {
      await api.post("/api/admin/gst/rate-freshness/verify", { note });
      setNotice("Recorded. The rates are confirmed current as of today.");
      await load();
    } catch (err) {
      setError(err?.response?.data?.error || "The verification could not be recorded.");
    } finally {
      setVerifying(false);
    }
  };

  const save = async (e) => {
    e.preventDefault();
    setSaving(true);
    setError("");
    setNotice("");
    try {
      // A cleared turnover box means "not known", which the server stores as no figure at all.
      const turnover = form.annualTurnover === "" || form.annualTurnover == null
        ? null : Number(form.annualTurnover);
      await api.post("/api/gst/configurations", {
        ...config, ...form, annualTurnover: turnover,
        tcsRegistrationDate: form.tcsRegistrationDate || null,
        // The saved account number is never sent to this page, so an empty box means "keep it".
        // Left undefined, it is not posted and the server leaves the stored one alone.
        nodalAccountNumber: form.nodalAccountNumber?.trim() || undefined,
      });
      setNotice("Saved. Re-checking compliance…");
      await load();
    } catch (err) {
      // The backend rejects a GSTIN that fails its checksum, a TCS registration that duplicates
      // the regular one, a malformed CIN or IFSC. Those messages say exactly what is wrong, so
      // they are shown as-is rather than replaced with a generic failure.
      setError(err?.response?.data?.error || err?.response?.data?.message
        || "The settings could not be saved.");
    } finally {
      setSaving(false);
    }
  };

  if (loading) return <p style={{ color: "#6b7280" }}>Loading…</p>;

  const ready = readiness?.ready;
  const blockers = readiness?.blockingProducts || [];
  const gaps = readiness?.marketplaceGaps || [];
  // The same subject as `gaps`, as a checklist rather than a list of complaints. Gaps alone read
  // identically whether every field was checked and passed or nothing was checked at all, and
  // before filing anything the question is "what has been confirmed?" not "any problems?".
  const identity = readiness?.marketplaceIdentity;
  const identityItems = identity?.items || [];
  const badInvoices = readiness?.invoicesTaxedByFallback || [];
  const freshness = readiness?.rateFreshness;
  const pendingNotifications = readiness?.pendingRateNotifications || [];
  const freshnessTone = {
    CURRENT: { border: "#bbf7d0", bg: "#f0fdf4", fg: "#15803d" },
    DUE: { border: "#fde68a", bg: "#fffbeb", fg: "#92400e" },
    OVERDUE: { border: "#fecaca", bg: "#fef2f2", fg: "#b91c1c" },
    NEVER_VERIFIED: { border: "#fecaca", bg: "#fef2f2", fg: "#b91c1c" },
  }[freshness?.status] || { border: "#e5e7eb", bg: "#fff", fg: "#374151" };

  return (
    <div>
      <h1 style={{ fontSize: "1.5rem", fontWeight: 700, margin: 0 }}>GST Compliance</h1>
      <p style={{ margin: "4px 0 1.5rem", color: "#6b7280", fontSize: "0.85rem" }}>
        There is no fallback tax rate. A product whose rate cannot be determined will not sell,
        so anything listed here has to be settled before it can.
      </p>

      {error && (
        <div style={{ ...card, borderColor: "#fecaca", background: "#fef2f2", color: "#b91c1c", marginBottom: "1rem", fontSize: "0.85rem" }}>
          {error}
        </div>
      )}
      {notice && (
        <div style={{ ...card, borderColor: "#bbf7d0", background: "#f0fdf4", color: "#15803d", marginBottom: "1rem", fontSize: "0.85rem" }}>
          {notice}
        </div>
      )}

      <div style={{
        ...card,
        borderColor: ready ? "#bbf7d0" : "#fde68a",
        background: ready ? "#f0fdf4" : "#fffbeb",
        marginBottom: "1.5rem",
      }}>
        <div style={{ fontWeight: 700, fontSize: "1.05rem", color: ready ? "#15803d" : "#92400e" }}>
          {ready ? "Ready to charge tax correctly"
            : blockers.length > 0 ? "Some products cannot be sold yet"
            : "Products are fine. Registration needs attention"}
        </div>
        <p style={{ margin: "6px 0 0", fontSize: "0.88rem", color: "#374151" }}>
          {readiness?.summary}
        </p>
      </div>

      {freshness && (
        <div style={{ ...card, borderColor: freshnessTone.border, background: freshnessTone.bg, marginBottom: "1.5rem" }}>
          <div style={{ display: "flex", justifyContent: "space-between", gap: "1rem", flexWrap: "wrap", alignItems: "flex-start" }}>
            <div style={{ flex: "1 1 22rem" }}>
              <h3 style={{ marginTop: 0, marginBottom: 4, fontSize: "1.05rem", fontWeight: 600, color: freshnessTone.fg }}>
                {freshness.status === "CURRENT" ? "Rates confirmed current"
                  : freshness.status === "DUE" ? "Rate check is due"
                  : freshness.status === "OVERDUE" ? "Rate check is overdue"
                  : "Rates have never been checked"}
              </h3>
              <p style={{ margin: 0, fontSize: "0.87rem", color: "#374151" }}>{freshness.message}</p>
              {freshness.lastVerifiedBy && (
                <p style={{ ...hint, marginTop: 6 }}>
                  Last confirmed by {freshness.lastVerifiedBy}
                  {freshness.daysSinceVerified != null && ` — ${freshness.daysSinceVerified} day(s) ago`}
                </p>
              )}
              <p style={{ ...hint, marginTop: 6 }}>{freshness.checkAt}</p>
            </div>
            <button type="button" onClick={confirmRatesCurrent} disabled={verifying}
                    style={{ ...btn, background: "#0f172a", color: "#fff", whiteSpace: "nowrap" }}>
              {verifying ? "Recording…" : "I have checked CBIC"}
            </button>
          </div>

          {pendingNotifications.length > 0 && (
            <div style={{ marginTop: "0.9rem", paddingTop: "0.8rem", borderTop: "1px solid rgba(0,0,0,0.08)" }}>
              <div style={{ fontWeight: 600, fontSize: "0.9rem", color: "#b91c1c" }}>
                Published but not applied
              </div>
              <ul style={{ fontSize: "0.85rem", color: "#374151", paddingLeft: "1.1rem", marginTop: 4 }}>
                {pendingNotifications.map((n) => (
                  <li key={n.notificationNumber} style={{ marginBottom: 3 }}>
                    <strong>{n.notificationNumber}</strong>
                    {n.effectiveFrom && ` — effective ${n.effectiveFrom}`}
                    {n.description && `. ${n.description}`}
                  </li>
                ))}
              </ul>
              <p style={{ ...hint, marginTop: 4 }}>
                Invoices are being raised at superseded rates until the rate seed is regenerated
                from these.
              </p>
            </div>
          )}
        </div>
      )}

      <GstRuleUpdates />

      {identity && (
        <div style={{ ...card, marginBottom: "1.5rem" }}>
          <div style={{ display: "flex", justifyContent: "space-between", alignItems: "baseline", gap: "1rem", flexWrap: "wrap" }}>
            <h3 style={{ marginTop: 0, marginBottom: 4, fontSize: "1.05rem", fontWeight: 600 }}>
              Marketplace registration
            </h3>
            <span style={{
              fontSize: "0.78rem", fontWeight: 600, padding: "2px 10px", borderRadius: "12px",
              background: identity.readyToFile ? "#E6F8F3" : "#FEF3C7",
              color: identity.readyToFile ? "#00788C" : "#92400E",
            }}>
              {identity.readyToFile ? "Complete" : `${identity.outstanding} outstanding`}
            </span>
          </div>
          <p style={{ ...hint, marginTop: 0, marginBottom: "0.9rem" }}>
            {identity.summary}
          </p>

          {!identity.configured ? (
            <p style={{ fontSize: "0.87rem", color: "#92400e", margin: 0 }}>
              Section 24(x) requires an e-commerce operator collecting TCS to register whatever its
              turnover. Until this is recorded, invoices have no supplier and there is nothing to
              file GSTR-8 under.
            </p>
          ) : (
            <div style={{ display: "flex", flexDirection: "column", gap: "0.55rem" }}>
              {identityItems.map((it) => {
                const ok = it.status === "OK";
                const invalid = it.status === "INVALID";
                const notNeeded = it.status === "NOT_NEEDED";
                return (
                  <div key={it.field} style={{ display: "flex", gap: "0.6rem", alignItems: "flex-start" }}>
                    <span style={{
                      flexShrink: 0, width: "1.1rem", textAlign: "center", fontWeight: 700,
                      color: ok ? "#00788C" : invalid ? "#B91C1C" : notNeeded ? "#6b7280" : "#92400E",
                    }}>
                      {ok ? "✓" : invalid ? "✗" : notNeeded ? "–" : "•"}
                    </span>
                    <div style={{ minWidth: 0 }}>
                      <div style={{ fontSize: "0.87rem", fontWeight: 600, color: "#111827" }}>
                        {it.label}
                        {it.value && (
                          <span style={{ fontWeight: 400, color: "#6b7280", marginLeft: "0.5rem", fontFamily: "monospace", fontSize: "0.8rem" }}>
                            {it.value}
                          </span>
                        )}
                        {!ok && (
                          <span style={{ fontWeight: 600, color: invalid ? "#B91C1C" : notNeeded ? "#6b7280" : "#92400E", marginLeft: "0.5rem", fontSize: "0.78rem" }}>
                            {invalid ? "invalid" : notNeeded ? "not needed" : "not set"}
                          </span>
                        )}
                      </div>
                      {/* The reason is shown only where something is wrong. Repeating it beside a
                          field that already passes turns a checklist into a wall of text. */}
                      {!ok && (
                        <div style={{ fontSize: "0.8rem", color: "#4b5563", marginTop: 2 }}>
                          {it.why}{it.fix ? ` ${it.fix}` : ""}
                        </div>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          )}

          {/* Anything the prose check raises that is not one of the fields above - the turnover
              warning in particular, which is a judgement about a value rather than a missing one. */}
          {gaps.length > 0 && (
            <div style={{ marginTop: "0.9rem", paddingTop: "0.8rem", borderTop: "1px solid rgba(0,0,0,0.08)" }}>
              <ul style={{ fontSize: "0.83rem", color: "#92400e", paddingLeft: "1.1rem", margin: 0 }}>
                {gaps.map((g, i) => <li key={i} style={{ marginBottom: 4 }}>{g}</li>)}
              </ul>
            </div>
          )}
        </div>
      )}

      <form onSubmit={save} style={{ ...card, marginBottom: "1.5rem" }}>
        <h3 style={{ marginTop: 0, fontSize: "1.05rem", fontWeight: 600 }}>Your registration</h3>
        <p style={{ ...hint, marginBottom: "1rem" }}>
          Printed on every invoice the marketplace issues and used to file its returns.
        </p>
        <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fill,minmax(230px,1fr))", gap: "1rem" }}>
          <div>
            <label style={lbl}>Legal entity name *</label>
            <input name="legalName" value={form.legalName || ""} onChange={change} style={inp} />
          </div>
          <div>
            <label style={lbl}>GSTIN *</label>
            <input name="gstin" value={form.gstin || ""} onChange={change} style={inp} placeholder="33AABCC1234D1Z5" />
            <span style={hint}>Your regular registration. Checked against its check digit.</span>
          </div>
          <div>
            <label style={lbl}>TCS GSTIN (section 52)</label>
            <input name="tcsGstin" value={form.tcsGstin || ""} onChange={change} style={inp} />
            <span style={hint}>
              A <strong>separate</strong> registration from the one above. GSTR-8 filed under the
              regular GSTIN is rejected, so TCS cannot be filed without it. Needed only when other
              sellers sell on this store.
            </span>
          </div>
          <div>
            <label style={lbl}>CIN</label>
            <input name="cin" value={form.cin || ""} onChange={change} style={inp} placeholder="U52100TN2025PTC167842" />
            <span style={hint}>Companies only. Leave blank for a proprietorship, partnership or LLP.</span>
          </div>
          <div>
            <label style={lbl}>PAN</label>
            <input name="pan" value={form.pan || ""} onChange={change} style={inp} />
            <span style={hint}>Filled from the GSTIN (characters 3-12) if left blank.</span>
          </div>
          <div>
            <label style={lbl}>State code *</label>
            <input name="stateCode" value={form.stateCode || ""} onChange={change} style={inp} placeholder="33" />
            <span style={hint}>Decides CGST+SGST (or UTGST for Union Territories without a legislature) vs IGST on commission invoices.</span>
          </div>
          <div>
            <label style={lbl}>Trade name</label>
            <input name="tradeName" value={form.tradeName || ""} onChange={change} style={inp} />
            <span style={hint}>Only if the certificate shows a trade name different from the legal name.</span>
          </div>
          <div>
            <label style={lbl}>TCS registration date</label>
            <input name="tcsRegistrationDate" type="date" value={form.tcsRegistrationDate || ""} onChange={change} style={inp} />
            <span style={hint}>From the section 52 certificate. TCS is collected from this date.</span>
          </div>
          <div>
            <label style={lbl}>Invoice number prefix</label>
            <input name="invoicePrefix" value={form.invoicePrefix || ""} onChange={change} style={inp} maxLength={6} placeholder="CS" />
            <span style={hint}>Up to 6 letters or digits, not used by another seller. Numbers run as PREFIX + YYMM + /00001, within GST's 16-character limit. Left as CS, a code for this seller is added (for example CS1A).</span>
          </div>
          <div style={{ gridColumn: "1 / -1" }}>
            <label style={lbl}>Registered address *</label>
            <textarea name="address" value={form.address || ""} onChange={change} rows={2}
              style={{ ...inp, resize: "vertical" }}
              placeholder="Door no, street, area, city, state, PIN" />
            <span style={hint}>As on the registration certificate, ending with the 6-digit PIN. Printed on every invoice and sent to the e-invoice portal.</span>
          </div>
          <div>
            <label style={lbl}>Aggregate turnover (₹, last financial year)</label>
            <input name="annualTurnover" type="number" min="0" step="1"
              value={form.annualTurnover ?? ""} onChange={change} style={inp} placeholder="e.g. 45000000" />
            <span style={hint}>
              {form.annualTurnover !== "" && form.annualTurnover != null && !Number.isNaN(Number(form.annualTurnover))
                ? `₹${Number(form.annualTurnover).toLocaleString("en-IN")} - `
                : ""}
              Above ₹5 crore, e-invoicing is compulsory and HSN codes need 6 digits. Leave blank if not known.
            </span>
          </div>
        </div>

        <h4 style={{ fontSize: "0.95rem", fontWeight: 600, margin: "1.4rem 0 0.2rem" }}>
          Nodal / escrow account
        </h4>
        <p style={{ ...hint, marginBottom: "0.8rem" }}>
          Money collected on behalf of sellers is held here, not owned. Keeping it separate from
          your own account is what makes settlement reconcilable.
        </p>
        <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fill,minmax(230px,1fr))", gap: "1rem" }}>
          <div><label style={lbl}>Bank</label><input name="nodalBankName" value={form.nodalBankName || ""} onChange={change} style={inp} /></div>
          <div><label style={lbl}>Account number</label><input name="nodalAccountNumber" value={form.nodalAccountNumber || ""} onChange={change} style={inp} autoComplete="off" />
            {config?.nodalAccountMasked && <span style={hint}>Saved: {config.nodalAccountMasked}. Leave empty to keep it.</span>}</div>
          <div><label style={lbl}>IFSC</label><input name="nodalIfsc" value={form.nodalIfsc || ""} onChange={change} style={inp} placeholder="HDFC0001234" /></div>
        </div>

        <button type="submit" disabled={saving} style={{ ...btn, background: "#16a34a", color: "#fff", marginTop: "1.2rem" }}>
          {saving ? "Saving…" : "Save registration"}
        </button>
      </form>

      {blockers.length > 0 && (
        <div style={{ ...card, marginBottom: "1.5rem" }}>
          <h3 style={{ marginTop: 0, fontSize: "1.05rem", fontWeight: 600 }}>
            Products that cannot be sold ({blockers.length})
          </h3>
          <p style={{ ...hint, marginBottom: "0.8rem" }}>
            Each of these is on sale but has no determinable rate. Until it is settled, an order
            containing it will be refused.
          </p>
          <div style={{ overflowX: "auto" }}>
            <table style={{ width: "100%", borderCollapse: "collapse", fontSize: "0.85rem", minWidth: 620 }}>
              <thead>
                <tr style={{ textAlign: "left", color: "#6b7280", fontSize: "0.72rem" }}>
                  <th style={th}>Product</th><th style={th}>HSN</th><th style={th}>Problem</th><th style={th}>What to do</th>
                </tr>
              </thead>
              <tbody>
                {blockers.map((b) => (
                  <tr key={b.productId} style={{ borderTop: "1px solid #f3f4f6" }}>
                    <td style={td}>{b.productName}</td>
                    <td style={{ ...td, fontFamily: "monospace" }}>{b.hsnCode || "—"}</td>
                    <td style={td}>{b.problem}</td>
                    <td style={{ ...td, color: "#15803d" }}>{b.fix}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {badInvoices.length > 0 && (
        <div style={{ ...card, borderColor: "#fecaca" }}>
          <h3 style={{ marginTop: 0, fontSize: "1.05rem", fontWeight: 600, color: "#b91c1c" }}>
            Invoices raised at the old fallback rate ({badInvoices.length})
          </h3>
          <p style={{ ...hint, marginBottom: "0.8rem" }}>
            These were taxed at a rate that was never lawful for those goods, before the fallback
            was removed. Each needs a credit note, and your accountant should see this list.
          </p>
          <div style={{ overflowX: "auto" }}>
            <table style={{ width: "100%", borderCollapse: "collapse", fontSize: "0.85rem", minWidth: 480 }}>
              <thead>
                <tr style={{ textAlign: "left", color: "#6b7280", fontSize: "0.72rem" }}>
                  <th style={th}>Invoice</th><th style={th}>Date</th><th style={th}>Seller GSTIN</th><th style={th}>Tax charged</th>
                </tr>
              </thead>
              <tbody>
                {badInvoices.map((i) => (
                  <tr key={i.invoiceId} style={{ borderTop: "1px solid #f3f4f6" }}>
                    <td style={td}>{i.invoiceNumber}</td>
                    <td style={td}>{i.invoiceDate}</td>
                    <td style={{ ...td, fontFamily: "monospace" }}>{i.sellerGstin}</td>
                    <td style={{ ...td, fontVariantNumeric: "tabular-nums" }}>₹{i.totalTax}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
};

const th = { padding: "0.5rem 0.6rem 0.5rem 0", fontWeight: 500 };
const td = { padding: "0.55rem 0.6rem 0.55rem 0", verticalAlign: "top" };

export default AdminGstCompliance;
