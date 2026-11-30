import React, { useState, useEffect } from "react";
import api from "../../api/axios";
import Pagination from "../../components/Pagination";
import { confirmAction, showMessage } from "../../components/ConfirmDialog";

const AdminRefunds = () => {
  const [refunds, setRefunds] = useState([]);
  const [loading, setLoading] = useState(true);
  const [page, setPage] = useState(1);
  const [totalPages, setTotalPages] = useState(1);

  const [retrying, setRetrying] = useState(null);

  const PAGE_SIZE = 20;

  const load = async () => {
    const res = await api.get("/api/admin/refunds");
    const all = Array.isArray(res.data) ? res.data : res.data.content || [];
    setTotalPages(Math.max(1, Math.ceil(all.length / PAGE_SIZE)));
    setRefunds(all.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE));
  };

  useEffect(() => {
    const fetch = async () => {
      setLoading(true);
      try { await load(); } catch (err) { console.error(err); }
      setLoading(false);
    };
    fetch();
  }, [page]); // eslint-disable-line react-hooks/exhaustive-deps

  const handleAction = async (id, action) => {
    const done = action === "APPROVE";
    if (!await confirmAction(done
      ? "Mark this refund as completed? This only records it and sends no money."
      : "Reject this refund? It will be recorded as not paid.")) return;
    try {
      await api.put(`/api/admin/refunds/${id}/status`, { status: done ? "COMPLETED" : "REJECTED" });
      await load();
    } catch (err) { showMessage("Failed to process"); }
  };

  const retry = async (r) => {
    const amount = `₹${(r.amount || 0).toFixed(2)}`;
    if (!await confirmAction(
      `Send the ${amount} refund for order #${r.orderId} again? This sends real money from your Razorpay balance to the customer.`,
      { confirmLabel: `Send ${amount}` })) return;
    setRetrying(r.id);
    try {
      const res = await api.post(`/api/admin/refunds/${r.id}/retry`);
      await load();
      if (res.data?.status === "FAILED") showMessage("Razorpay refused the refund again. The reason is in the Reason column. No money was sent.");
      else if (res.data?.status === "PENDING") showMessage("Razorpay accepted the refund. It is on its way to the customer.");
      else showMessage("The refund was completed successfully.");
    } catch (err) {
      showMessage(err.response?.data?.error || "Could not reach the server. Reload this page to see whether the refund went through before trying again.");
    }
    setRetrying(null);
  };

  if (loading) return <div style={{ textAlign: "center", padding: "3rem" }}>Loading...</div>;

  return (
    <div>
      <h1 style={{ fontSize: "1.5rem", fontWeight: 600, marginBottom: "1.5rem" }}>Refunds</h1>
      <div style={{ overflowX: "auto" }}>
        <table style={{ width: "100%", borderCollapse: "collapse", fontSize: "0.85rem" }}>
          <thead><tr style={{ background: "#f8fafc" }}><th style={thStyle}>Refund #</th><th style={thStyle}>Order #</th><th style={thStyle}>Amount</th><th style={thStyle}>Reason</th><th style={thStyle}>Status</th><th style={thStyle}>Actions</th></tr></thead>
          <tbody>
            {refunds.map((r) => (
              <tr key={r.id || r._id}>
                <td style={tdStyle}>{(r.id || r._id)?.toString().slice(-8)}</td><td style={tdStyle}>{r.orderId}</td><td style={tdStyle}>&#8377;{(r.amount || 0).toFixed(2)}</td>
                <td style={tdStyle}>{r.reason}</td><td style={tdStyle}>{r.status}</td>
                <td style={tdStyle}>
                  {r.status === "PENDING" && (
                    <>
                      <button onClick={() => handleAction(r.id || r._id, "APPROVE")} style={{ padding: "0.2rem 0.5rem", background: "#16a34a", color: "#fff", border: "none", borderRadius: 4, cursor: "pointer", marginRight: "0.25rem", fontSize: "0.8rem" }}>Approve</button>
                      <button onClick={() => handleAction(r.id || r._id, "REJECT")} style={{ padding: "0.2rem 0.5rem", background: "#dc2626", color: "#fff", border: "none", borderRadius: 4, cursor: "pointer", fontSize: "0.8rem" }}>Reject</button>
                    </>
                  )}
                  {r.status === "FAILED" && r.orderId && !r.returnRequestId && (
                    <button onClick={() => retry(r)} disabled={retrying !== null} style={{ padding: "0.2rem 0.5rem", background: "#00788C", color: "#fff", border: "none", borderRadius: 4, cursor: retrying !== null ? "wait" : "pointer", fontSize: "0.8rem", whiteSpace: "nowrap" }}>
                      {retrying === r.id ? "Sending..." : "Try again"}
                    </button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <Pagination page={page} totalPages={totalPages} onPage={setPage} />
    </div>
  );
};
const thStyle = { padding: "0.75rem", borderBottom: "1px solid #e2e8f0", textAlign: "left", fontWeight: 600 };
const tdStyle = { padding: "0.5rem 0.75rem", borderBottom: "1px solid #e2e8f0" };
export default AdminRefunds;
