import { useEffect, useRef, useState } from 'react';
import type { FormEvent, KeyboardEvent } from 'react';
import { ApiError, apiRequest, isUnauthorizedError } from '../lib/api';
import type { AuthSession } from '../lib/auth';
import type { ChatEntry } from '../lib/chat';
import { formatChatTime } from '../lib/chat';
import './ChatPanel.css';

type ChatPanelProps = {
  matchId: string;
  session: AuthSession | null;
  messages: ChatEntry[];
  historyLoading: boolean;
  historyError: string | null;
  onRetryHistory: () => void;
  onUnauthorized: () => void;
  onSignIn: () => void;
  onMessageSent: (message: ChatEntry) => void;
};

function SendIcon() {
  return (
    <svg
      width="16"
      height="16"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      <path d="M4 12l16-8-6 16-3-6-7-2z" />
    </svg>
  );
}

export function ChatPanel({
  matchId,
  session,
  messages,
  historyLoading,
  historyError,
  onRetryHistory,
  onUnauthorized,
  onSignIn,
  onMessageSent,
}: ChatPanelProps) {
  const [text, setText] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [rateSeconds, setRateSeconds] = useState(0);
  const [unread, setUnread] = useState(false);

  const logRef = useRef<HTMLDivElement | null>(null);
  const atBottomRef = useRef(true);
  const previousCountRef = useRef(messages.length);

  useEffect(() => {
    if (rateSeconds <= 0) {
      return;
    }
    const timer = window.setTimeout(() => {
      setRateSeconds((value) => (value > 0 ? value - 1 : 0));
    }, 1000);
    return () => window.clearTimeout(timer);
  }, [rateSeconds]);

  useEffect(() => {
    const element = logRef.current;
    if (!element) {
      return;
    }
    if (atBottomRef.current) {
      element.scrollTop = element.scrollHeight;
      setUnread(false);
    } else if (messages.length > previousCountRef.current) {
      setUnread(true);
    }
    previousCountRef.current = messages.length;
  }, [messages]);

  function handleScroll() {
    const element = logRef.current;
    if (!element) {
      return;
    }
    const atBottom = element.scrollHeight - element.scrollTop - element.clientHeight <= 40;
    atBottomRef.current = atBottom;
    if (atBottom) {
      setUnread(false);
    }
  }

  function scrollToNewest() {
    const element = logRef.current;
    if (element) {
      element.scrollTop = element.scrollHeight;
    }
    atBottomRef.current = true;
    setUnread(false);
  }

  async function sendMessage() {
    if (submitting || rateSeconds > 0) {
      return;
    }
    const trimmed = text.trim();
    if (!trimmed) {
      setError('Enter a message.');
      return;
    }
    if (!session) {
      setError('Sign in to chat');
      onSignIn();
      return;
    }
    setSubmitting(true);
    setError(null);
    try {
      const saved = await apiRequest<ChatEntry>(
        `/api/matches/${encodeURIComponent(matchId)}/chat`,
        { method: 'POST', token: session.token, body: { text: trimmed } },
      );
      setText('');
      onMessageSent(saved);
    } catch (caught) {
      if (caught instanceof ApiError) {
        if (isUnauthorizedError(caught)) {
          onUnauthorized();
          setError('Sign in to chat');
        } else if (caught.status === 422) {
          setError('Message blocked by moderation');
        } else if (caught.status === 429) {
          const seconds = Math.max(1, caught.retryAfterSeconds ?? 1);
          setRateSeconds(seconds);
        } else if (caught.status === 400) {
          setError(caught.message || 'Message could not be sent.');
        } else if (caught.status === 0) {
          setError('Network error. Try again.');
        } else {
          setError('Message could not be sent. Try again.');
        }
      } else {
        setError('Message could not be sent. Try again.');
      }
    } finally {
      setSubmitting(false);
    }
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    void sendMessage();
  }

  function handleKeyDown(event: KeyboardEvent<HTMLTextAreaElement>) {
    if (event.key === 'Enter' && !event.shiftKey) {
      event.preventDefault();
      void sendMessage();
    }
  }

  const sendDisabled = submitting || rateSeconds > 0 || text.trim().length === 0;

  return (
    <section className="panel chat-panel" aria-labelledby="chat-heading">
      <h2 id="chat-heading" className="section-label">
        Chat
      </h2>

      <div
        className="chat-log"
        role="log"
        aria-live="polite"
        aria-relevant="additions"
        aria-label="Chat messages"
        ref={logRef}
        onScroll={handleScroll}
        data-testid="chat-log"
      >
        {historyLoading && messages.length === 0 ? (
          <div className="chat-loading" aria-busy="true">
            <span className="sr-only">Loading chat</span>
            <span className="skeleton skeleton--row skeleton--small" aria-hidden="true" />
            <span className="skeleton skeleton--row skeleton--small" aria-hidden="true" />
          </div>
        ) : historyError && messages.length === 0 ? (
          <div className="chat-history-error">
            <p className="form-error" role="alert">
              {historyError}
            </p>
            <button type="button" className="secondary-button" onClick={onRetryHistory}>
              Retry
            </button>
          </div>
        ) : messages.length === 0 ? (
          <p className="muted chat-empty">No messages yet</p>
        ) : (
          <ol className="chat-list">
            {messages.map((message, index) => {
              const own = Boolean(session && message.userId === session.user.id);
              const time = formatChatTime(message.createdAt);
              const key = message.id !== undefined && message.id !== null
                ? `id-${message.id}`
                : `idx-${index}`;
              return (
                <li key={key} className={`chat-item${own ? ' chat-item--own' : ''}`}>
                  <div className="chat-meta">
                    <span className="chat-name">{message.name || 'Fan'}</span>
                    {own ? <span className="chat-you">You</span> : null}
                    {time ? <time className="chat-time num">{time}</time> : null}
                  </div>
                  <p className="chat-text">{message.text}</p>
                </li>
              );
            })}
          </ol>
        )}
      </div>

      {unread ? (
        <button type="button" className="secondary-button new-messages" onClick={scrollToNewest}>
          New messages
        </button>
      ) : null}

      {!session ? (
        <div className="chat-signin">
          <p className="muted">Sign in to chat</p>
          <button type="button" className="secondary-button" onClick={onSignIn}>
            Sign in
          </button>
        </div>
      ) : (
        <form className="chat-composer" onSubmit={handleSubmit}>
          <label className="sr-only" htmlFor="chat-input">
            Message
          </label>
          <textarea
            id="chat-input"
            className="textarea-input chat-input"
            value={text}
            maxLength={500}
            rows={2}
            placeholder="Message"
            aria-describedby="chat-counter"
            onChange={(event) => {
              setText(event.target.value.slice(0, 500));
              setError(null);
            }}
            onKeyDown={handleKeyDown}
          />
          <div className="chat-composer-row">
            <span id="chat-counter" className="char-count num">
              {text.length}/500
            </span>
            <button
              type="submit"
              className="primary-button"
              disabled={sendDisabled}
              aria-busy={submitting || undefined}
            >
              <SendIcon />
              Send
            </button>
          </div>
        </form>
      )}

      {rateSeconds > 0 ? (
        <p className="form-error" role="alert">
          Slow down. Try again in {rateSeconds}s
        </p>
      ) : error ? (
        <p className="form-error" role="alert">
          {error}
        </p>
      ) : null}
    </section>
  );
}
