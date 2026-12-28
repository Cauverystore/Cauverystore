import React, { useCallback, useEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { Helmet } from "react-helmet-async";
import api from "../../api/axios";
import useAltText from "../../hooks/useAltText";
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
const EXT = {
  "image/jpeg": "jpg", "image/png": "png", "image/webp": "webp", "image/gif": "gif",
  "video/mp4": "mp4", "video/3gpp": "3gp", "audio/ogg": "ogg", "audio/mpeg": "mp3", "audio/mp4": "m4a",
  "audio/aac": "aac", "audio/amr": "amr", "application/pdf": "pdf",
};
/** A file name Windows can open: the customer's own name if WhatsApp gave one, always with an extension. */
const fileName = (name, label, messageId, mime) => {
  const ext = EXT[mime];
  let n = (name || `whatsapp-${label.replace(/\s+/g, "-")}-${messageId}`).replace(/[^\w.\- ]+/g, "_").slice(0, 120);
  if (ext && !/\.[a-z0-9]{2,5}$/i.test(n)) n += `.${ext}`;
  else if (!ext && !/\.[a-z0-9]{2,5}$/i.test(n)) n += ".bin";
  return n;
};
const saveToComputer = (url, name) => {
  const a = document.createElement("a");
  a.href = url;
  a.download = name;
  document.body.appendChild(a);
  a.click();
  a.remove();
};

// Only the store's own map link opens: a customer's typed links stay as plain text.
const mapLink = (m) => (m.author === "CUSTOMER" && m.body?.startsWith("[Location]")
  ? m.body.match(/https:\/\/www\.google\.com\/maps\?q=-?\d+(\.\d+)?,-?\d+(\.\d+)?$/)?.[0] : undefined);

/** A customer's photo, video, voice note or file. Fetched only when asked for, through the staff-only server. */
const Attachment = ({ messageId, type, name }) => {
  const altText = useAltText();
  const [file, setFile] = useState(null); // { url, mime }
  const [state, setState] = useState("idle"); // idle, loading, error
  const [error, setError] = useState("");
  useEffect(() => () => { if (file) URL.revokeObjectURL(file.url); }, [file]);

  const label = type === "image" ? "photo" : type === "video" ? "video" : type === "audio" ? "voice note" : type === "sticker" ? "sticker" : "file";

  const fetchFile = async () => {
    if (file) return file;
    setState("loading");
    try {
      const r = await api.get(`/api/admin/messages/attachment/${messageId}`, { responseType: "blob" });
      const f = { url: URL.createObjectURL(r.data), mime: (r.data.type || "").toLowerCase() };
      setFile(f);
      setState("idle");
      return f;
    } catch (err) {
      let msg = "The file could not be opened. Please try again.";
      try { msg = JSON.parse(await err.response.data.text()).error || msg; } catch { /* keep the plain message */ }
      setError(msg);
      setState("error");
      return null;
    }
  };
  const download = async () => {
    const f = await fetchFile();
    if (f) saveToComputer(f.url, fileName(name, label, messageId, f.mime));
  };

  const busy = state === "loading";
  const downloadButton = <button className="md-btn soft" disabled={busy} onClick={download}>{busy ? "Please wait..." : `Download ${label}`}</button>;
  let shown = null;
  if (file && SHOW_INLINE.includes(file.mime)) shown = <img src={file.url} alt={altText.customerPhoto()} />;
  else if (file && file.mime.startsWith("audio/")) shown = <audio controls src={file.url} />;
  else if (file && file.mime.startsWith("video/")) shown = <video controls src={file.url} />;
  const canShow = type === "image" || type === "video" || type === "audio" || type === "sticker";

  return (
    <div className="md-att">
      {shown}
      <div className="md-att-row">
        {!file && canShow && <button className="md-btn soft" disabled={busy} onClick={fetchFile}>{busy ? "Opening..." : `Open ${label}`}</button>}
        {downloadButton}
      </div>
      {name && <small>{name}</small>}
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
  const [newName, setNewName] = useState(null); // null when the name is not being edited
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
    setNewName(null);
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

  const followUp = () => {
    if (!window.confirm("Send the approved follow-up message on WhatsApp? It asks the customer to reply. WhatsApp charges a small fee for it.")) return;
    run(async () => {
      const id = openId;
      try {
        await api.post(`/api/admin/messages/${id}/follow-up`);
      } finally {
        await loadThread(id, false);
      }
    }, "Follow-up sent. When the customer replies, you can chat normally again.");
  };

  const setStatus = (status) => run(async () => {
    await api.put(`/api/admin/messages/${openId}/status`, { status });
    await loadThread(openId, false);
  }, status === "CLOSED" ? "Chat closed" : "Chat reopened");

  const saveName = (e) => {
    e.preventDefault();
    run(async () => {
      const id = openId;
      await api.put(`/api/admin/messages/${id}/name`, { name: newName });
      if (openRef.current === id) setNewName(null);
      await loadThread(id, false);
    }, "Name saved");
  };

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
                  <div>
                    {newName === null ? (
                      <><strong>{c.name}</strong> <button className="md-rename" onClick={() => setNewName(c.named ? c.name : "")}>Edit name</button></>
                    ) : (
                      <form className="md-name" onSubmit={saveName}>
                        <input aria-label="Customer name" autoFocus maxLength={80} value={newName} placeholder="Customer name"
                          onChange={(e) => setNewName(e.target.value)} onKeyDown={(e) => e.key === "Escape" && setNewName(null)} />
                        <button className="md-btn" type="submit" disabled={busy}>Save</button>
                        <button className="md-btn soft" type="button" onClick={() => setNewName(null)}>Cancel</button>
                      </form>
                    )}
                    <small>{NAME[c.channel]}{c.phone ? ` · ${c.phone}` : ""}{c.userId ? " · signed-in shopper" : ""}</small>
                  </div>
                  <span>
                    <button className="md-btn soft" disabled={busy} onClick={() => setStatus(c.status === "CLOSED" ? "OPEN" : "CLOSED")}>{c.status === "CLOSED" ? "Reopen" : "Close"}</button>
                    <button className="md-btn danger" disabled={busy} onClick={remove}>Delete</button>
                  </span>
                </div>
                <div className="md-msgs">
                  {thread.messages.map((m) => (
                    <div key={m.id} className={`md-msg ${m.author === "CUSTOMER" ? "in" : "out"}${m.status === "FAILED" ? " failed" : ""}`}>
                      <p>{m.body}</p>
                      {mapLink(m) && <a className="md-map" href={mapLink(m)} target="_blank" rel="noopener noreferrer">Open map</a>}
                      {m.attachment && <Attachment messageId={m.id} type={m.attachment.type} name={m.attachment.name} />}
                      <small>
                        {m.author === "BOT" ? "Automatic · " : m.author === "FOLLOWUP" ? "Follow-up · " : ""}{when(m.createdAt)}
                        {m.status === "FAILED" && ` · Not sent: ${m.reason}`}
                        {m.status === "SENDING" && " · Sending"}
                        {m.author === "CUSTOMER" && m.reason && ["PREVIEW", "NEEDS_PERSON"].includes(m.status) && ` · ${m.status === "PREVIEW" ? "Preview: " : ""}${m.reason}`}
                      </small>
                    </div>
                  ))}
                  <div ref={endRef} />
                </div>
                <div className="md-reply">
                  {blocked && <p className="md-err">The customer last wrote more than 24 hours ago. {NAME[c.channel]} does not allow a normal reply until they write again.</p>}
                  {blocked && c.canFollowUp && (
                    <div className="md-row md-follow">
                      <small>Send WhatsApp's approved follow-up asking them to reply. When they do, you can send your reply. Small fee per follow-up.</small>
                      <button className="md-btn" disabled={busy} onClick={followUp}>{busy ? "Please wait..." : "Send follow-up"}</button>
                    </div>
                  )}
                  {blocked && c.channel === "WHATSAPP" && !c.canFollowUp && (
                    <p className="md-hint">{c.followUpReady
                      ? "A follow-up was already sent since their last message, or they last wrote more than 7 days ago."
                      : "The follow-up message is not set up yet (WHATSAPP_FOLLOWUP_TEMPLATE in Railway)."}</p>
                  )}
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
