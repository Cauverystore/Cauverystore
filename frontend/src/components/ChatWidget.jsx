import React, { useCallback, useEffect, useRef, useState } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import { useAuth } from "../context/AuthContext";
import { useWishlist } from "../context/WishlistContext";
import { sendChatMessage, performChatAction, sendToPerson, loadPersonChat } from "../services/chatService";
import "../styles/chat-widget.css";
import { useTranslation } from "react-i18next";
import i18n from "../i18n";

let uid = 0;
const nextId = () => `msg-${Date.now()}-${uid++}`;

// Shopping bag with a speech bubble: the store's shopping assistant.
const AssistantIcon = () => (
  <svg className="cw-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <path d="M5 8h11l-.6 4" />
    <path d="M8 8V6.5a3 3 0 0 1 6 0V8" />
    <path d="M5 8 4 20h7" />
    <path d="M14 14.5h7a1 1 0 0 1 1 1V20a1 1 0 0 1-1 1h-4.5L14 23v-2a1 1 0 0 1-1-1v-4.5a1 1 0 0 1 1-1z" />
    <circle cx="16" cy="17.75" r="0.4" fill="currentColor" />
    <circle cx="18.5" cy="17.75" r="0.4" fill="currentColor" />
  </svg>
);

const CloseIcon = () => (
  <svg className="cw-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <line x1="18" y1="6" x2="6" y2="18" />
    <line x1="6" y1="6" x2="18" y2="18" />
  </svg>
);

const SendIcon = () => (
  <svg className="cw-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <line x1="22" y1="2" x2="11" y2="13" />
    <polygon points="22 2 15 22 11 13 2 9 22 2" />
  </svg>
);

const WELCOME = {
  id: "welcome",
  from: "bot",

  get text() {
    return i18n.t("chatWidget.hiIMTheCauvery");
  },

  actions: [],
  quickReplies: ["Show me best sellers", "Any offers right now?", "Track my order", "Help"]
};

const TOKEN_KEY = "cs_person_chat";
const readToken = () => {
  try { return localStorage.getItem(TOKEN_KEY); } catch { return null; }
};
const keepToken = (token) => {
  try { token ? localStorage.setItem(TOKEN_KEY, token) : localStorage.removeItem(TOKEN_KEY); } catch { /* storage blocked: the chat lasts until the page closes */ }
};

const ChatWidget = () => {
  const {
    t: tr
  } = useTranslation();

  const [open, setOpen] = useState(false);
  const [messages, setMessages] = useState([]);
  const [input, setInput] = useState("");
  const [busy, setBusy] = useState(false);
  const scrollRef = useRef(null);
  // Latest messages, read when sending so the recent conversation goes along with each question.
  const messagesRef = useRef([]);
  useEffect(() => {
    messagesRef.current = messages;
  }, [messages]);
  const inputRef = useRef(null);
  const widgetRef = useRef(null);
  const launcherRef = useRef(null);
  const navigate = useNavigate();
  const { isAuthenticated } = useAuth();
  const wishlist = useWishlist();

  const { pathname } = useLocation();
  // Talking to a person: on while personMode is true; the token survives a page change.
  const [personMode, setPersonMode] = useState(() => !!readToken());
  const [personMessages, setPersonMessages] = useState([]);
  const [personNote, setPersonNote] = useState("");
  const tokenRef = useRef(readToken());
  // Reused when the visitor presses Send again after a failure, so the store keeps one copy.
  const unsentRef = useRef(null);

  const refreshPerson = useCallback(async () => {
    const token = tokenRef.current;
    if (!token) return;
    try {
      const { data } = await loadPersonChat(token);
      if (tokenRef.current === token) setPersonMessages(data.items || []);
    } catch (err) {
      // The chat was removed, or belongs to another signed-in shopper: forget it here.
      if (err?.response?.status === 404 && tokenRef.current === token) {
        tokenRef.current = null;
        keepToken(null);
        setPersonMessages([]);
        setPersonMode(false);
      }
    }
  }, []);

  useEffect(() => {
    if (!open || !personMode) return undefined;
    refreshPerson();
    const t = setInterval(() => { if (!document.hidden) refreshPerson(); }, 8000);
    return () => clearInterval(t);
  }, [open, personMode, refreshPerson]);

  const sendPerson = async (text) => {
    const trimmed = text.trim();
    if (!trimmed || busy) return;
    setBusy(true);
    setPersonNote("");
    if (unsentRef.current?.text !== trimmed) {
      unsentRef.current = { text: trimmed, id: `${Date.now()}-${Math.random().toString(36).slice(2, 12)}` };
    }
    try {
      const { data } = await sendToPerson(tokenRef.current, trimmed, unsentRef.current.id);
      if (data?.token) {
        tokenRef.current = data.token;
        keepToken(data.token);
      }
      unsentRef.current = null;
      setInput("");
      await refreshPerson();
    } catch (err) {
      if (err?.response?.status === 404) {
        tokenRef.current = null;
        keepToken(null);
      }
      setPersonNote(i18n.t(err?.response?.status === 429 ? "chatWidget.personTooMany" : "chatWidget.personFailed"));
    } finally {
      setBusy(false);
    }
  };

  const closeWidget = useCallback(() => {
    setOpen(false);
  }, []);

  useEffect(() => {
    if (!open) return;
    const onKeyDown = (e) => {
      if (e.key === "Escape") { closeWidget(); return; }
      if (e.key === "Tab") {
        const widget = widgetRef.current;
        if (!widget) return;
        const els = Array.from(widget.querySelectorAll('button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])'))
          .filter((el) => !el.disabled);
        if (els.length === 0) return;
        const first = els[0];
        const last = els[els.length - 1];
        if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
        else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
      }
    };
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, [open, closeWidget]);

  useEffect(() => {
    if (!open) {
      launcherRef.current?.focus();
    }
  }, [open]);

  const appendBot = useCallback((data) => {
    // Remember which products this reply listed, in order, for "the second one" follow-ups.
    const cards = data?.data?.products?.length ? data.data.products : data?.data?.product ? [data.data.product] : [];
    const listed = cards.length
      ? cards.map((p) => p.id)
      : [...new Set((data?.actions || []).map((a) => a.productId).filter(Boolean))];
    if (data?.data?.cartChanged) window.dispatchEvent(new Event("cart:updated"));
    if (data?.data?.wishlistChanged) wishlist.refresh();
    setMessages((prev) => [
      ...prev,
      {
        id: nextId(),
        from: "bot",
        text: data?.reply || i18n.t("msgs.chatNoUnderstand"),
        actions: data?.actions || [],
        quickReplies: data?.quickReplies || [],
        productIds: listed,
      },
    ]);
  }, [wishlist]);

  const scrollToBottom = () => {
    requestAnimationFrame(() => {
      if (scrollRef.current) {
        scrollRef.current.scrollTop = scrollRef.current.scrollHeight;
      }
    });
  };

  useEffect(() => {
    scrollToBottom();
  }, [messages, personMessages, personMode, busy, open]);

  useEffect(() => {
    if (open && messages.length === 0) {
      setMessages([WELCOME]);
    }
    if (open) {
      const t = setTimeout(() => inputRef.current?.focus(), 50);
      return () => clearTimeout(t);
    }
  }, [open, messages.length]);

  const runServerAction = useCallback(
    async (action) => {
      setBusy(true);
      try {
        const { data } = await performChatAction(action);
        if (action.type === "ADD_TO_CART" || action.type === "REMOVE_FROM_CART" || action.type === "MOVE_TO_CART") {
          window.dispatchEvent(new Event("cart:updated"));
        }
        if (action.type === "ADD_TO_WISHLIST" || action.type === "MOVE_TO_CART") {
          wishlist.refresh();
        }
        appendBot(data);
      } catch {
        appendBot({
          reply: i18n.t("msgs.chatError"),
          intent: "error",
          actions: [],
          quickReplies: [],
        });
      } finally {
        setBusy(false);
      }
    },
    [appendBot, wishlist]
  );

  const sendText = useCallback(
    async (text) => {
      if (!text || !text.trim() || busy) return;
      const trimmed = text.trim();
      const history = messagesRef.current
        .filter((m) => m.text)
        .slice(-10)
        .map((m) => ({ role: m.from === "user" ? "user" : "assistant", text: m.text }));
      setMessages((prev) => [...prev, { id: nextId(), from: "user", text: trimmed, actions: [], quickReplies: [] }]);
      setInput("");
      setBusy(true);
      try {
        const lastList = [...messagesRef.current].reverse().find((m) => m.productIds?.length);
        const { data } = await sendChatMessage(trimmed, history, { productIds: lastList?.productIds || [] });
        appendBot(data);
      } catch {
        appendBot({
          reply: i18n.t("msgs.chatNetwork"),
          intent: "error",
          actions: [],
          quickReplies: [],
        });
      } finally {
        setBusy(false);
      }
    },
    [busy, appendBot]
  );

  const handleAction = useCallback(
    async (action) => {
      if (busy) return;
      const type = action.type;
      switch (type) {
        case "QUICK_REPLY":
          await sendText(action.message || action.label);
          break;
        case "VIEW_PRODUCT":
          navigate(`/product/${action.productId}`);
          closeWidget();
          break;
        case "TRACK_ORDER":
          navigate(`/orders/${action.orderId}`);
          closeWidget();
          break;
        case "VIEW_CART":
          navigate("/cart");
          closeWidget();
          break;
        case "VIEW_WISHLIST":
          navigate("/wishlist");
          closeWidget();
          break;
        case "VIEW_ORDERS":
          navigate("/orders");
          closeWidget();
          break;
        case "VIEW_OFFERS":
          navigate("/offers");
          closeWidget();
          break;
        case "CHECKOUT":
          navigate("/checkout");
          closeWidget();
          break;
        case "LOGIN":
          navigate("/login");
          closeWidget();
          break;
        case "REGISTER":
          navigate("/register");
          closeWidget();
          break;
        case "CONTACT":
          navigate("/contact");
          closeWidget();
          break;
        case "SUPPORT_TICKET":
          navigate("/support-tickets");
          closeWidget();
          break;
        case "ADD_TO_CART":
        case "REMOVE_FROM_CART":
        case "MOVE_TO_CART":
        case "ADD_TO_WISHLIST":
          await runServerAction(action);
          break;
        default:
          break;
      }
    },
    [busy, navigate, closeWidget, runServerAction, sendText]
  );

  const handleSubmit = (e) => {
    e.preventDefault();
    if (personMode) sendPerson(input);
    else sendText(input);
  };

  const lastBotMessage = [...messages].reverse().find((m) => m.from === "bot");

  if (/^\/messages-desk(\/|$)/.test(pathname)) return null;

  return (
    <>
      {open && (
        <div className="cw-widget" role="dialog" aria-modal="true" aria-label={tr("chatWidget.cauveryStoreAssistantChat")} ref={widgetRef}>
          <div className="cw-header">
            <div className="cw-header-info">
              <div className="cw-avatar">
                <AssistantIcon />
              </div>
              <div>
                <div className="cw-title">{tr("chatWidget.cauveryStoreAssistant")}</div>
                <div className="cw-subtitle">{isAuthenticated ? tr("chatWidget.onlineHereToHelp") : tr("chatWidget.onlineShoppingHelp")}</div>
              </div>
            </div>
            <button className="cw-close" onClick={closeWidget} aria-label={tr("chatWidget.closeChat")}>
              <CloseIcon />
            </button>
          </div>

          <div className="cw-body" ref={scrollRef} aria-live="polite">
            {personMode && (
              <div className="cw-row cw-bot"><div className="cw-bubble"><div className="cw-text">{tr("chatWidget.personIntro")}</div></div></div>
            )}
            {personMode && personMessages.map((m) => (
              <div key={m.id} className={`cw-row ${m.from === "user" ? "cw-user" : "cw-bot"}`}>
                <div className="cw-bubble"><div className="cw-text" style={{ whiteSpace: "pre-wrap", overflowWrap: "anywhere" }}>{m.text}</div></div>
              </div>
            ))}
            {!personMode && messages.map((m) => (
              <div key={m.id} className={`cw-row cw-${m.from}`}>
                <div className="cw-bubble">
                  <div className="cw-text">{m.text}</div>
                  {m.actions && m.actions.length > 0 && (
                    <div className="cw-actions">
                      {m.actions.map((a, i) => (
                        <button key={i} className="cw-action" onClick={() => handleAction(a)} disabled={busy}>
                          {a.label}
                        </button>
                      ))}
                    </div>
                  )}
                  {m.quickReplies && m.quickReplies.length > 0 && (
                    <div className="cw-quick">
                      {m.quickReplies.map((q, i) => (
                        <button key={i} className="cw-chip" onClick={() => handleAction({ type: "QUICK_REPLY", label: q, message: q })} disabled={busy}>
                          {q}
                        </button>
                      ))}
                    </div>
                  )}
                </div>
              </div>
            ))}
            {busy && !personMode && (
              <div className="cw-row cw-bot">
                <div className="cw-bubble cw-typing">
                  <span />
                  <span />
                  <span />
                </div>
              </div>
            )}
          </div>

          <div className="cw-person">
            {personNote && <div role="alert">{personNote}</div>}
            <button type="button" className="cw-chip" disabled={busy} onClick={() => { setPersonNote(""); setPersonMode((p) => !p); }}>
              {tr(personMode ? "chatWidget.backToAssistant" : "chatWidget.talkToPerson")}
            </button>
          </div>
          <form className="cw-inputbar" onSubmit={handleSubmit}>
            <input
              ref={inputRef}
              className="cw-input"
              value={input}
              onChange={(e) => setInput(e.target.value)}
              placeholder={tr(personMode ? "chatWidget.personPlaceholder" : "chatWidget.askAboutProductsOrdersOffers")}
              maxLength={2000}
              disabled={busy}
              aria-label={tr("chatWidget.typeAMessage")}
            />
            <button className="cw-send" type="submit" disabled={busy || !input.trim()} aria-label={tr("chatWidget.sendMessage")}>
              <SendIcon />
            </button>
          </form>
        </div>
      )}

      <button
        className={`cw-launcher${open ? " cw-launcher-open" : ""}`}
        ref={launcherRef}
        onClick={() => setOpen((o) => !o)}
        aria-label={open ? tr("chatWidget.closeChat") : tr("chatWidget.openChatAssistant")}
        title={open ? undefined : tr("chatWidget.launcherLabel")}
      >
        {open ? <CloseIcon /> : <AssistantIcon />}
        {!open && <span className="cw-launcher-label">{tr("chatWidget.launcherLabel")}</span>}
      </button>
    </>
  );
};

export default ChatWidget;
