import { useEffect, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { ApiError, apiRequest, isUnauthorizedError } from '../lib/api';
import type { AuthSession } from '../lib/auth';
import {
  getSpeechRecognitionConstructor,
  type SpeechRecognitionLike,
} from '../lib/speech';
import './AskPanel.css';

type AskPanelProps = {
  matchId: string;
  session: AuthSession | null;
  onUnauthorized: () => void;
};

type AskResult = {
  question: string;
  answer: string;
};

const QUICK_CHIPS = [
  { label: 'Top scorer', question: 'Who is the top scorer?' },
  { label: 'Current score', question: 'What is the current score?' },
  { label: 'Run rate', question: 'What is the run rate?' },
  { label: 'Wickets', question: 'How many wickets have fallen?' },
  { label: 'Last ball', question: 'What was the last ball?' },
];

function MicIcon() {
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
      <rect x="9" y="3" width="6" height="11" rx="3" />
      <path d="M5 11a7 7 0 0 0 14 0" />
      <path d="M12 18v3" />
    </svg>
  );
}

export function AskPanel({ matchId, session, onUnauthorized }: AskPanelProps) {
  const [question, setQuestion] = useState('');
  const [pending, setPending] = useState(false);
  const [result, setResult] = useState<AskResult | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [lastQuestion, setLastQuestion] = useState('');
  const [rateSeconds, setRateSeconds] = useState(0);
  const [voiceSupported] = useState(() => getSpeechRecognitionConstructor() !== null);
  const [listening, setListening] = useState(false);
  const [voiceError, setVoiceError] = useState<string | null>(null);
  const recognitionRef = useRef<SpeechRecognitionLike | null>(null);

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
    return () => {
      const recognition = recognitionRef.current;
      if (recognition) {
        try {
          if (recognition.abort) {
            recognition.abort();
          } else {
            recognition.stop();
          }
        } catch {
          // Ignore cleanup errors from the browser speech API.
        }
      }
    };
  }, []);

  async function askQuestion(raw: string) {
    const trimmed = raw.trim();
    if (!trimmed) {
      setError('Enter a question.');
      return;
    }
    if (pending) {
      return;
    }
    setPending(true);
    setError(null);
    setResult(null);
    setLastQuestion(trimmed);
    try {
      const data = await apiRequest<{ answer?: string }>(
        `/api/matches/${encodeURIComponent(matchId)}/ask`,
        {
          method: 'POST',
          body: { question: trimmed },
          token: session?.token ?? null,
        },
      );
      setResult({
        question: trimmed,
        answer: typeof data.answer === 'string' ? data.answer : '',
      });
    } catch (caught) {
      if (caught instanceof ApiError) {
        if (isUnauthorizedError(caught)) {
          onUnauthorized();
          setError('Sign in and try again.');
        } else if (caught.status === 429) {
          setRateSeconds(Math.max(1, caught.retryAfterSeconds ?? 1));
        } else if (caught.status === 400) {
          setError(caught.message || 'Enter a question up to 300 characters.');
        } else if (caught.status === 0) {
          setError('Network error. Try again.');
        } else {
          setError('Could not get an answer. Try again.');
        }
      } else {
        setError('Could not get an answer. Try again.');
      }
    } finally {
      setPending(false);
    }
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    void askQuestion(question);
  }

  function handleChip(chipQuestion: string) {
    setQuestion(chipQuestion);
    setLastQuestion(chipQuestion);
    void askQuestion(chipQuestion);
  }

  function toggleVoice() {
    if (listening) {
      recognitionRef.current?.stop();
      setListening(false);
      return;
    }
    const SpeechRecognition = getSpeechRecognitionConstructor();
    if (!SpeechRecognition) {
      return;
    }
    setVoiceError(null);
    try {
      const recognition = new SpeechRecognition();
      recognition.lang = document.documentElement.lang || 'en';
      recognition.interimResults = false;
      recognition.maxAlternatives = 1;
      recognition.continuous = false;
      recognition.onresult = (event) => {
        const transcript = event.results?.[0]?.[0]?.transcript?.trim() ?? '';
        setListening(false);
        if (transcript) {
          setQuestion(transcript);
          setLastQuestion(transcript);
          void askQuestion(transcript);
        }
      };
      recognition.onerror = (event) => {
        setListening(false);
        if (event.error === 'not-allowed' || event.error === 'service-not-allowed') {
          setVoiceError('Microphone permission denied.');
        } else {
          setVoiceError('Voice input failed. Try again.');
        }
      };
      recognition.onend = () => {
        setListening(false);
      };
      recognitionRef.current = recognition;
      recognition.start();
      setListening(true);
    } catch {
      setListening(false);
      setVoiceError('Voice input is not available.');
    }
  }

  return (
    <section className="panel ask-panel" aria-labelledby="ask-heading">
      <h2 id="ask-heading" className="section-label">
        Ask
      </h2>

      <div className="quick-chips" role="group" aria-label="Quick questions">
        {QUICK_CHIPS.map((chip) => (
          <button
            key={chip.label}
            type="button"
            className="chip-button"
            disabled={pending}
            onClick={() => handleChip(chip.question)}
          >
            {chip.label}
          </button>
        ))}
      </div>

      <form className="ask-form" onSubmit={handleSubmit}>
        <label className="sr-only" htmlFor="ask-input">
          Ask the match
        </label>
        <div className="ask-input-row">
          <input
            id="ask-input"
            className="text-input"
            type="text"
            maxLength={300}
            value={question}
            placeholder="Ask about this match"
            onChange={(event) => setQuestion(event.target.value)}
          />
          {voiceSupported ? (
            <button
              type="button"
              className="icon-button"
              aria-label="Ask by voice"
              aria-pressed={listening}
              onClick={toggleVoice}
            >
              <MicIcon />
            </button>
          ) : null}
          <button
            type="submit"
            className="primary-button"
            disabled={pending || rateSeconds > 0}
            aria-busy={pending || undefined}
          >
            Ask
          </button>
        </div>
      </form>

      {listening ? (
        <p className="voice-status" role="status">
          Listening
        </p>
      ) : null}
      {voiceError ? (
        <p className="field-error" role="alert">
          {voiceError}
        </p>
      ) : null}

      {pending ? (
        <div className="ask-pending" data-testid="ask-pending" aria-busy="true">
          <span className="sr-only">Checking the match record</span>
          <span className="skeleton skeleton--label" aria-hidden="true" />
          <span className="skeleton skeleton--answer-line" aria-hidden="true" />
          <span className="skeleton skeleton--answer-line skeleton--short" aria-hidden="true" />
        </div>
      ) : null}

      {rateSeconds > 0 ? (
        <p className="form-error" role="alert">
          Too many questions. Try again in {rateSeconds}s
        </p>
      ) : error ? (
        <div className="ask-error">
          <p className="form-error" role="alert">
            {error}
          </p>
          <button
            type="button"
            className="secondary-button"
            onClick={() => void askQuestion(lastQuestion || question)}
          >
            Retry
          </button>
        </div>
      ) : null}

      {result ? (
        <article className="answer-card" aria-label="Answer" data-testid="ask-answer">
          <p className="answer-question">{result.question}</p>
          <p className="answer-text">{result.answer}</p>
          <p className="answer-caption">from recorded deliveries</p>
        </article>
      ) : null}
    </section>
  );
}
