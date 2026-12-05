import React, { useCallback, useEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { Helmet } from "react-helmet-async";
import api from "../../api/axios";
import AdminInbox from "../../admin/support/AdminInbox";
import "./messages-desk.css";

const CHANNELS = [
  { id: "", label: "All chats" },
  { id: "WEB", label: "Website chat" },
  { id: "TELEGRAM", label: "Telegram" },
  { id: "WHATSAPP", label: "WhatsApp" },
  { id: "INSTAGRAM", label: "Instagram" },
  { id: "FACEBOOK", label: "Facebook" },
];
const NAME = Object.fromEntries(CHANNELS.map((c) => [c.id, c.label]));
const REFRESH_MS = 15000;

const when = (iso) => {
  if (!iso) return "";
  const d = new Date(iso);
  return isNaN(d) ? "" : d.toLocaleString("en-IN", { day: "2-digit", month: "short", hour: "2-digit", minute: "2-digit", timeZone: "Asia/Kolkata" });
};
const problem = (err, fallback) => err?.response?.data?.error || fallback;

const SHOW_INLINE = ["image/jpeg", "image/png", "image/webp", "image/gif"];
const safeName = (name, type) => (name || `${type || "file"}-from-whatsapp`).replace(/[^\w.\- ]+/g, "_").slice(0, 120);

/** A customer's photo or file. Fetched only when opened, through the staff-only server, never stored. */
const Attachment = ({ messageId, type, name }) => {
  const [file, setFile] = useState(null); // { url, mime }
  const [state, setState] = useState("idle"); // idle, loading, error
  const [error, setError] = useState("");
  useEffect(() => () => { if (file) URL.revokeObjectURL(file.url); }, [file]);

  const load = async () => {
    setState("loading");
    try {
      const r = await api.get(`/api/admin/messages/attachment/${messageId}`, { responseType: "blob" });
      const mime = (r.data.type || "").toLowerCase();
      setFile({ url: URL.createObjectURL(r.data), mime });
      setState("idle");
    } catch (err) {
      let msg = "The file could not be opened. Please try again.";
      try { msg = JSON.parse(await err.response.data.text()).error || msg; } catch { /* keep the plain message */ }
      setError(msg);
      setState("error");
    }
  };

  const label = type === "image" ? "photo" : type === "video" ? "video" : type === "audio" ? "voice note" : type === "sticker" ? "sticker" : "file";
  if (file && SHOW_INLINE.includes(file.mime)) {
    return <div className="md-att"><img src={file.url} alt={`Photo sent by the customer`} /><a href={file.url} download={safeName(name, type)}>Save {label}</a></div>;
  }
  if (file && file.mime.startsWith("audio/")) {
    return <div className="md-att"><audio controls src={file.url} /><a href={file.url} download={safeName(name, type)}>Save {label}</a></div>;
  }
  if (file && file.mime.startsWith("video/")) {
    return <div className="md-att"><video controls src={file.url} /><a href={file.url} download={safeName(name, type)}>Save {label}</a></div>;
  }
  if (file) {
    return <div className="md-att"><a className="md-btn soft" href={file.url} download={safeName(name, type)}>Download {name || label}</a></div>;
  }
  return (
    <div className="md-att">
      <button className="md-btn soft" disabled={state === "loading"} onClick={load}>{state === "loading" ? "Opening..." : `Open ${label}`}</button>
      {state === "error" && <p className="md-err">{error}</p>}
    </div>
  );
};

/** The messages dashboard: every customer chat and email in one place. Staff only. */
const MessagesDesk = () => {
  const [view, setView] = useState("chats"); // chats, email or health
  const [channel, setChannel] = useState("");
  const [onlyWaiting, setOnlyWaiting] = useState(false);
  const [page, setPage] = useState(0);
  const [data, setData] = useState(null);
  const [health, setHealth] = useState([]);
  const [openId, setOpenId] = useState(null);
  const [thread, setThread] = useState(null);
  const [draft, setDraft] = useState("");
  const [busy, setBusy] = useState(false);
  const [note, setNote] = useState(null);
  const endRef = useRef(null);
  const openRef = useRef(null);
  const listSeq = useRef(0);

  const say = (text, bad) => setNote({ text, bad });

  const loadList = useCallback(async () => {
    const seq = ++listSeq.current;
    try {
      const { data: d } = await api.get("/api/admin/messages", { params: { channel: channel || undefined, status: onlyWaiting ? "NEEDS_PERSON" : undefined, page } });
      // A slow answer for an earlier filter must not replace a newer one.
      if (seq === listSeq.current) setData(d);
    } catch (err) {
      if (seq === listSeq.current) say(problem(err, "Could not load the messages. Trying again shortly."), true);
    }
  }, [channel, onlyWaiting, page]);

  const loadHealth = useCallback(async () => {
    try { setHealth((await api.get("/api/admin/messages/channels")).data); } catch { /* the list shows its own error */ }
  }, []);

  const loadThread = useCallback(async (id, fillDraft) => {
    try {
      const { data: d } = await api.get(`/api/admin/messages/${id}`);
      if (openRef.current !== id) return;
      setThread(d);
      if (fillDraft) {
        const last = [...d.messages].reverse().find((m) => m.author === "CUSTOMER");
        setDraft(last && ["PREVIEW", "NEEDS_PERSON"].includes(last.status) ? last.suggestion || "" : "");
      }
    } catch (err) {
      if (openRef.current === id) say(problem(err, "Could not open this chat."), true);
    }
  }, []);

  useEffect(() => { loadList(); loadHealth(); }, [loadList, loadHealth]);
  useEffect(() => {
    const t = setInterval(() => {
      if (document.hidden) return;
      loadList();
      loadHealth();
      if (openRef.current) loadThread(openRef.current, false);
    }, REFRESH_MS);
    return () => clearInterval(t);
  }, [loadList, loadHealth, loadThread]);

  const count = thread?.messages?.length;
  useEffect(() => { endRef.current?.scrollIntoView({ block: "nearest" }); }, [count, openId]);

  const open = (id) => {
    openRef.current = id;
    setOpenId(id);
    setThread(null);
    setDraft("");
    setNote(null);
    if (id) loadThread(id, true).then(loadList);
  };

  const run = async (work, done) => {
    setBusy(true);
    setNote(null);
    try {
      await work();
      if (done) say(done);
    } catch (err) {
      say(problem(err, "That did not work. Please try again."), true);
    } finally {
      setBusy(false);
      loadList();
    }
  };

  const send = () => run(async () => {
    const id = openId;
    try {
      await api.post(`/api/admin/messages/${id}/reply`, { text: draft });
      if (openRef.current === id) setDraft("");
    } finally {
      await loadThread(id, false);
    }
  }, "Reply sent");

  const setStatus = (status) => run(async () => {
    await api.put(`/api/admin/messages/${openId}/status`, { status });
    await loadThread(openId, false);
  }, status === "CLOSED" ? "Chat closed" : "Chat reopened");

  const remove = () => {
    if (!window.confirm("Delete this whole chat from the store? This cannot be undone.")) return;
    run(async () => { await api.delete(`/api/admin/messages/${openId}`); open(null); }, "Chat deleted");
  };

  const connectTelegram = () => run(async () => { await api.post("/api/admin/messages/telegram/connect"); loadHealth(); }, "Telegram is connected");

  const c = thread?.conversation;
  const blocked = c?.windowClosed;

  return (
    <div className="md-page">
      <Helmet>
        <title>Messages | Cauvery Store</title>
        <meta name="robots" content="noindex,nofollow" />
      </Helmet>
      <header className="md-top">
        <h1>Messages</h1>
        <nav aria-label="Messages sections">
          <button className={view === "chats" ? "on" : ""} onClick={() => setView("chats")}>Chats{data?.unread > 0 && <b>{data.unread}</b>}</button>
          <button className={view === "email" ? "on" : ""} onClick={() => setView("email")}>Email{data?.unreadEmails > 0 && <b>{data.unreadEmails}</b>}</button>
          <button className={view === "health" ? "on" : ""} onClick={() => setView("health")}>Channels</button>
        </nav>
        <span className="md-mode">Automatic replies: <strong>{!data ? "..." : data.live ? "On" : "Preview only"}</strong></span>
        <Link to="/admin">Admin</Link>
      </header>

      {note && <div className={`md-note${note.bad ? " bad" : ""}`} role="status">{note.text}<button aria-label="Dismiss" onClick={() => setNote(null)}>&times;</button></div>}

      {view === "email" && <main className="md-plain"><AdminInbox /></main>}

      {view === "health" && (
        <main className="md-plain">
          <p>A channel works after its keys are added in Railway. The keys are never shown here.</p>
          <div className="md-channels">
            {health.map((h) => (
              <section key={h.channel}>
                <h2>{NAME[h.channel]}</h2>
                <p className={h.configured ? "md-ok" : "md-off"}>{h.configured ? "Set up" : "Not set up"}</p>
                <p>Last message: {when(h.lastReceivedAt) || "none yet"}</p>
                {h.lastError && <p className="md-err">Last problem ({when(h.lastErrorAt)}): {h.lastError}</p>}
                {h.channel === "TELEGRAM" && h.configured && <button className="md-btn" disabled={busy} onClick={connectTelegram}>Connect Telegram</button>}
              </section>
            ))}
          </div>
        </main>
      )}

      {view === "chats" && (
        <main className={`md-chats${openId ? " has-open" : ""}`}>
          <aside className="md-list" aria-label="Chats">
            <div className="md-filters">
              <select aria-label="Channel" value={channel} onChange={(e) => { setChannel(e.target.value); setPage(0); }}>
                {CHANNELS.map((x) => <option key={x.id} value={x.id}>{x.label}</option>)}
              </select>
              <label><input type="checkbox" checked={onlyWaiting} onChange={(e) => { setOnlyWaiting(e.target.checked); setPage(0); }} /> Waiting ({data?.waiting ?? 0})</label>
            </div>
            {data && data.items.length === 0 && <p className="md-empty">{onlyWaiting ? "Nobody is waiting." : "No chats yet."}</p>}
            {data?.items.map((x) => (
              <button key={x.id} className={`md-item${x.id === openId ? " on" : ""}${x.unread ? " unread" : ""}`} onClick={() => open(x.id)}>
                <span className="md-row"><strong>{x.name}</strong><small>{when(x.lastMessageAt)}</small></span>
                <span className="md-row"><small>{NAME[x.channel]}</small>{x.status === "NEEDS_PERSON" ? <em>Waiting</em> : x.status === "CLOSED" ? <small>Closed</small> : null}</span>
                <span className="md-prev">{x.preview}</span>
              </button>
            ))}
            {data?.totalPages > 1 && (
              <div className="md-pages">
                <button disabled={page === 0} onClick={() => setPage((p) => p - 1)}>Newer</button>
                <span>{page + 1} / {data.totalPages}</span>
                <button disabled={page + 1 >= data.totalPages} onClick={() => setPage((p) => p + 1)}>Older</button>
              </div>
            )}
          </aside>

          <section className="md-thread" aria-label="Chat">
            {!openId && <p className="md-empty">Choose a chat to read it.</p>}
            {openId && !c && <p className="md-empty">Opening...</p>}
            {openId && c && (
              <>
                <div className="md-head">
                  <button className="md-back" onClick={() => open(null)}>&larr; Chats</button>
                  <div><strong>{c.name}</strong><small>{NAME[c.channel]}{c.phone ? ` · ${c.phone}` : ""}{c.userId ? " · signed-in shopper" : ""}</small></div>
                  <span>
                    <button className="md-btn soft" disabled={busy} onClick={() => setStatus(c.status === "CLOSED" ? "OPEN" : "CLOSED")}>{c.status === "CLOSED" ? "Reopen" : "Close"}</button>
                    <button className="md-btn danger" disabled={busy} onClick={remove}>Delete</button>
                  </span>
                </div>
                <div className="md-msgs">
                  {thread.messages.map((m) => (
                    <div key={m.id} className={`md-msg ${m.author === "CUSTOMER" ? "in" : "out"}${m.status === "FAILED" ? " failed" : ""}`}>
                      <p>{m.body}</p>
                      {m.attachment && <Attachment messageId={m.id} type={m.attachment.type} name={m.attachment.name} />}
                      <small>
                        {m.author === "BOT" ? "Automatic · " : ""}{when(m.createdAt)}
                        {m.status === "FAILED" && ` · Not sent: ${m.reason}`}
                        {m.status === "SENDING" && " · Sending"}
                        {m.author === "CUSTOMER" && m.reason && ["PREVIEW", "NEEDS_PERSON"].includes(m.status) && ` · ${m.status === "PREVIEW" ? "Preview: " : ""}${m.reason}`}
                      </small>
                    </div>
                  ))}
                  <div ref={endRef} />
                </div>
                <div className="md-reply">
                  {blocked && <p className="md-err">The customer last wrote more than 24 hours ago. {NAME[c.channel]} does not allow a reply until they write again.</p>}
                  <textarea aria-label="Your reply" rows={4} value={draft} onChange={(e) => setDraft(e.target.value)} placeholder="Write a reply" disabled={blocked} />
                  <div className="md-row"><small>Check the draft before sending.</small><button className="md-btn" disabled={busy || blocked || !draft.trim()} onClick={send}>{busy ? "Please wait..." : "Send"}</button></div>
                </div>
              </>
            )}
          </section>
        </main>
      )}
    </div>
  );
};

export default MessagesDesk;
