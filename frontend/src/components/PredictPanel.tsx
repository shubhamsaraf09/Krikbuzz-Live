import { useEffect, useRef, useState } from 'react';
import type { FormEvent, KeyboardEvent } from 'react';
import { ApiError, apiRequest, isUnauthorizedError } from '../lib/api';
import type { AuthSession } from '../lib/auth';
import './PredictPanel.css';

type OpenOver = {
  innings: number;
  over: number;
  open: boolean;
};

type Prediction = {
  id?: number;
  matchId?: string;
  innings: number;
  over: number;
  bucket: string;
  points: number | null;
};

type Bucket = '0-5' | '6-10' | '11+';
const BUCKETS: Bucket[] = ['0-5', '6-10', '11+'];

type Feedback = {
  kind: 'submitted' | 'locked' | 'duplicate' | 'error';
  message: string;
};

type PredictPanelProps = {
  matchId: string;
  session: AuthSession | null;
  overKey: string;
  onUnauthorized: () => void;
  onSignIn: () => void;
};

function LockIcon() {
  return (
    <svg
      className="panel-icon"
      width="16"
      height="16"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      aria-hidden="true"
    >
      <rect x="5" y="11" width="14" height="10" rx="1" />
      <path d="M8 11V8a4 4 0 0 1 8 0v3" />
    </svg>
  );
}

export function PredictPanel({
  matchId,
  session,
  overKey,
  onUnauthorized,
  onSignIn,
}: PredictPanelProps) {
  const token = session?.token ?? null;

  const [openOver, setOpenOver] = useState<OpenOver | null>(null);
  const [loadingOpen, setLoadingOpen] = useState(false);
  const [openError, setOpenError] = useState<string | null>(null);
  const [reloadOpen, setReloadOpen] = useState(0);
  const [selected, setSelected] = useState<Bucket | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [feedback, setFeedback] = useState<Feedback | null>(null);

  const [predictions, setPredictions] = useState<Prediction[]>([]);
  const [mineLoading, setMineLoading] = useState(false);
  const [mineError, setMineError] = useState(false);
  const [reloadMine, setReloadMine] = useState(0);

  const radioRefs = useRef<Array<HTMLInputElement | null>>([]);

  useEffect(() => {
    if (!token) {
      setOpenOver(null);
      setLoadingOpen(false);
      setOpenError(null);
      return;
    }
    let cancelled = false;
    setLoadingOpen(true);
    setOpenError(null);
    setOpenOver(null);
    setSelected(null);
    setFeedback(null);
    apiRequest<OpenOver>(
      `/api/matches/${encodeURIComponent(matchId)}/predictions/open`,
    )
      .then((data) => {
        if (!cancelled) {
          setOpenOver(data);
        }
      })
      .catch((error: unknown) => {
        if (cancelled) {
          return;
        }
        if (isUnauthorizedError(error)) {
          onUnauthorized();
          return;
        }
        setOpenError('Cannot load the next over.');
      })
      .finally(() => {
        if (!cancelled) {
          setLoadingOpen(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [matchId, token, overKey, reloadOpen, onUnauthorized]);

  useEffect(() => {
    if (!token) {
      setPredictions([]);
      setMineError(false);
      setMineLoading(false);
      return;
    }
    let cancelled = false;
    setMineLoading(true);
    setMineError(false);
    apiRequest<{ predictions?: Prediction[] }>(
      `/api/matches/${encodeURIComponent(matchId)}/predictions/mine`,
      { token },
    )
      .then((data) => {
        if (!cancelled) {
          setPredictions(Array.isArray(data.predictions) ? data.predictions : []);
        }
      })
      .catch((error: unknown) => {
        if (cancelled) {
          return;
        }
        if (isUnauthorizedError(error)) {
          onUnauthorized();
          return;
        }
        setMineError(true);
      })
      .finally(() => {
        if (!cancelled) {
          setMineLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [matchId, token, overKey, reloadMine, onUnauthorized]);

  function handleRadioKeyDown(event: KeyboardEvent<HTMLInputElement>, index: number) {
    let nextIndex: number | null = null;
    if (event.key === 'ArrowRight' || event.key === 'ArrowDown') {
      nextIndex = (index + 1) % BUCKETS.length;
    } else if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') {
      nextIndex = (index - 1 + BUCKETS.length) % BUCKETS.length;
    }
    if (nextIndex === null) {
      return;
    }
    event.preventDefault();
    setSelected(BUCKETS[nextIndex]);
    radioRefs.current[nextIndex]?.focus();
  }

  async function submitPrediction(event?: FormEvent<HTMLFormElement>) {
    event?.preventDefault();
    if (!session || !openOver || !selected || submitting) {
      return;
    }
    setSubmitting(true);
    setFeedback(null);
    try {
      const view = await apiRequest<Prediction>(
        `/api/matches/${encodeURIComponent(matchId)}/predictions`,
        {
          method: 'POST',
          token: session.token,
          body: { innings: openOver.innings, over: openOver.over, bucket: selected },
        },
      );
      const bucket = view && typeof view.bucket === 'string' ? view.bucket : selected;
      setFeedback({ kind: 'submitted', message: `Prediction saved: ${bucket}` });
      setReloadMine((value) => value + 1);
    } catch (error) {
      if (error instanceof ApiError) {
        if (error.status === 401) {
          onUnauthorized();
          setFeedback({ kind: 'error', message: 'Sign in to predict' });
        } else if (error.status === 409) {
          const message = error.message.toLowerCase();
          if (message.includes('locked')) {
            setFeedback({ kind: 'locked', message: 'Over is locked' });
          } else if (message.includes('already predicted')) {
            setFeedback({ kind: 'duplicate', message: 'Already predicted this over' });
          } else {
            setFeedback({ kind: 'error', message: error.message || 'Could not save the prediction.' });
          }
        } else if (error.status === 400) {
          setFeedback({ kind: 'error', message: error.message || 'Check the prediction and try again.' });
        } else if (error.status === 0) {
          setFeedback({ kind: 'error', message: 'Network error. Try again.' });
        } else {
          setFeedback({ kind: 'error', message: 'Could not save the prediction.' });
        }
      } else {
        setFeedback({ kind: 'error', message: 'Could not save the prediction.' });
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <section className="panel" aria-labelledby="predict-heading">
      <h2 id="predict-heading" className="section-label">
        Predict
      </h2>

      {!session ? (
        <div className="predict-gate">
          <p className="gate-message">Sign in to predict</p>
          <button type="button" className="secondary-button" onClick={onSignIn}>
            Sign in
          </button>
        </div>
      ) : loadingOpen ? (
        <div className="predict-loading" aria-busy="true">
          <span className="sr-only">Loading the next over</span>
          <span className="skeleton skeleton--label" aria-hidden="true" />
          <span className="skeleton skeleton--chips" aria-hidden="true" />
        </div>
      ) : openError ? (
        <div className="predict-error">
          <p className="form-error" role="alert">
            {openError}
          </p>
          <button
            type="button"
            className="secondary-button"
            onClick={() => setReloadOpen((value) => value + 1)}
          >
            Retry
          </button>
        </div>
      ) : openOver ? (
        <>
          <p className="panel-title">
            Predict over {openOver.over + 1}, innings {openOver.innings}
          </p>

          {feedback?.kind === 'submitted' ? (
            <p className="predict-message predict-message--saved" role="status">
              {feedback.message}
            </p>
          ) : !openOver.open ? (
            <p className="predict-message predict-message--locked" role="alert">
              <LockIcon />
              Over is locked
            </p>
          ) : feedback?.kind === 'locked' || feedback?.kind === 'duplicate' ? (
            <p
              className={`predict-message predict-message--${feedback.kind}`}
              role="alert"
            >
              {feedback.kind === 'locked' ? <LockIcon /> : null}
              {feedback.message}
            </p>
          ) : (
            <form className="predict-form" onSubmit={submitPrediction}>
              <fieldset className="bucket-group">
                <legend className="field-label">Runs in over {openOver.over + 1}</legend>
                <div className="bucket-options">
                  {BUCKETS.map((bucket, index) => (
                    <label key={bucket} className="bucket-option">
                      <input
                        ref={(element) => {
                          radioRefs.current[index] = element;
                        }}
                        type="radio"
                        name={`bucket-${openOver.innings}-${openOver.over}`}
                        value={bucket}
                        className="bucket-radio"
                        checked={selected === bucket}
                        onChange={() => setSelected(bucket)}
                        onKeyDown={(event) => handleRadioKeyDown(event, index)}
                      />
                      <span className="bucket-option__box">{bucket}</span>
                    </label>
                  ))}
                </div>
              </fieldset>
              {feedback?.kind === 'error' ? (
                <div className="predict-error">
                  <p className="form-error" role="alert">
                    {feedback.message}
                  </p>
                  <button type="button" className="secondary-button" onClick={() => void submitPrediction()}>
                    Retry
                  </button>
                </div>
              ) : null}
              <button
                type="submit"
                className="primary-button"
                disabled={!selected || submitting}
                aria-busy={submitting || undefined}
              >
                Submit
              </button>
            </form>
          )}
        </>
      ) : null}

      {session ? (
        <section className="my-predictions" aria-label="Your predictions">
          <h3 className="section-label">Your predictions</h3>
          {mineLoading && predictions.length === 0 ? (
            <span className="skeleton skeleton--row skeleton--small" aria-hidden="true" />
          ) : mineError ? (
            <p className="muted">Cannot load your predictions.</p>
          ) : predictions.length === 0 ? (
            <p className="muted">No predictions yet</p>
          ) : (
            <ul className="prediction-list">
              {predictions.map((prediction) => (
                <li
                  key={`${prediction.innings}-${prediction.over}`}
                  className="prediction-item"
                >
                  <span className="prediction-over">
                    Innings {prediction.innings}, over {prediction.over + 1}
                  </span>
                  <span className="prediction-bucket">{prediction.bucket}</span>
                  <span className="prediction-points num">
                    {prediction.points === null || prediction.points === undefined
                      ? 'Pending'
                      : `${prediction.points} pts`}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </section>
      ) : null}
    </section>
  );
}
