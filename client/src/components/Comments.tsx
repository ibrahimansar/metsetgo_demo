import { useEffect, useRef, useState } from "react";
import { Card, ErrorBanner, formatDateTime } from "./ui";
import { notifyApi, type Colleague, type Comment } from "../notify/api";
import { useAuth } from "../auth";

/** Notes between the people working a case. Type @ to mention a colleague: they get notified. */
export default function Comments({ caseId }: { caseId: string }) {
  const { session } = useAuth();
  const [comments, setComments] = useState<Comment[] | null>(null);
  const [people, setPeople] = useState<Colleague[]>([]);
  const [text, setText] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const area = useRef<HTMLTextAreaElement>(null);

  const load = () => notifyApi.comments(caseId).then(setComments).catch((e) => setError(e.message));
  useEffect(() => {
    load();
    notifyApi.directory().then(setPeople).catch(() => undefined);
  }, [caseId]); // eslint-disable-line react-hooks/exhaustive-deps

  // The @word being typed right now, if any. The caret comes from the textarea itself, at the
  // moment it is needed: a value captured during render can be one keystroke out of date.
  const [caret, setCaret] = useState(0);
  const typing = /@([a-z0-9._-]*)$/i.exec(text.slice(0, caret))?.[1];
  const suggestions = typing === undefined ? [] : people
    .filter((p) => p.username !== session?.user.username)
    .filter((p) => p.username.includes(typing.toLowerCase()) || p.displayName.toLowerCase().includes(typing.toLowerCase()))
    .slice(0, 5);

  function mention(p: Colleague) {
    const el = area.current;
    const value = el?.value ?? text;
    const at = el?.selectionStart ?? value.length;
    const head = value.slice(0, at);
    if (!/@[a-z0-9._-]*$/i.test(head)) return;
    const before = head.replace(/@([a-z0-9._-]*)$/i, `@${p.username} `);
    const next = before + value.slice(at);
    setText(next);
    setCaret(before.length);
    setTimeout(() => {
      el?.focus();
      el?.setSelectionRange(before.length, before.length);
    }, 0);
  }

  async function post() {
    setBusy(true);
    setError(null);
    try {
      await notifyApi.addComment(caseId, text);
      setText("");
      setCaret(0);
      load();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const names = new Map(people.map((p) => [p.username, p.displayName]));
  const render = (body: string) =>
    body.split(/(@[a-z0-9][a-z0-9._@-]+)/gi).map((part, i) => {
      const user = part.startsWith("@") ? part.slice(1).toLowerCase().replace(/[.-]+$/, "") : null;
      return user && names.has(user)
        ? <span key={i} className="mention" title={names.get(user)}>{part}</span>
        : <span key={i}>{part}</span>;
    });

  return (
    <Card title="Comments" subtitle="Type @ to bring a colleague in — they are notified.">
      <div className="stack-lg">
        {error && <ErrorBanner message={error} />}
        {comments && comments.length === 0 && <div className="faint">No comments yet.</div>}
        {comments?.map((c) => (
          <div key={c.id} className="comment">
            <div className="avatar sm">{c.authorName.split(/\s+/).map((w) => w[0]).slice(0, 2).join("").toUpperCase()}</div>
            <div>
              <div className="comment-meta"><strong>{c.authorName}</strong> <span className="faint">{formatDateTime(c.createdAt)}</span></div>
              <div className="comment-body">{render(c.body)}</div>
            </div>
          </div>
        ))}
        <div className="comment-box">
          <textarea ref={area} rows={3} value={text} placeholder="Add a note for the team… (@ to mention)"
            onChange={(e) => { setText(e.target.value); setCaret(e.target.selectionStart ?? e.target.value.length); }}
            onSelect={(e) => setCaret(e.currentTarget.selectionStart ?? 0)}
            onKeyDown={(e) => {
              if (e.key === "Enter" && (e.metaKey || e.ctrlKey) && text.trim()) post();
              if (e.key === "Tab" && suggestions[0]) { e.preventDefault(); mention(suggestions[0]); }
            }} />
          {suggestions.length > 0 && (
            <div className="mention-list">
              {suggestions.map((p) => (
                <button key={p.username} type="button" onMouseDown={(e) => { e.preventDefault(); mention(p); }}>
                  <strong>{p.displayName}</strong> <span className="faint mono">@{p.username}</span>
                  {p.roles[0] && <span className="faint"> · {p.roles[0]}</span>}
                </button>
              ))}
            </div>
          )}
          <div className="btn-row">
            <button className="btn primary" disabled={busy || !text.trim()} onClick={post}>Comment</button>
            <span className="faint">⌘/Ctrl + Enter</span>
          </div>
        </div>
      </div>
    </Card>
  );
}
