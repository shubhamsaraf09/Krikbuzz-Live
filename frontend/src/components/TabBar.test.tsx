import { afterEach, describe, expect, it } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { useState } from 'react';
import { TabBar } from './TabBar';
import type { TabId, TabItem } from './TabBar';

const TABS: TabItem[] = [
  { id: 'live', label: 'Live' },
  { id: 'predict', label: 'Predict' },
  { id: 'chat', label: 'Chat' },
  { id: 'ask', label: 'Ask' },
];

function Harness() {
  const [active, setActive] = useState<TabId>('live');
  return <TabBar tabs={TABS} activeTab={active} onChange={setActive} />;
}

afterEach(() => {
  cleanup();
});

describe('TabBar', () => {
  it('uses the ARIA tabs pattern and moves with arrow keys, Home and End', () => {
    render(<Harness />);
    expect(screen.getByRole('tablist')).toBeTruthy();
    const live = screen.getByRole('tab', { name: 'Live' });
    const predict = screen.getByRole('tab', { name: 'Predict' });
    const chat = screen.getByRole('tab', { name: 'Chat' });
    const ask = screen.getByRole('tab', { name: 'Ask' });

    expect(live.getAttribute('aria-selected')).toBe('true');
    expect(live.getAttribute('aria-controls')).toBe('panel-live');
    expect(predict.getAttribute('tabindex')).toBe('-1');

    live.focus();
    fireEvent.keyDown(live, { key: 'ArrowRight' });
    expect(predict.getAttribute('aria-selected')).toBe('true');
    expect(document.activeElement).toBe(predict);

    fireEvent.keyDown(predict, { key: 'ArrowRight' });
    expect(chat.getAttribute('aria-selected')).toBe('true');
    expect(document.activeElement).toBe(chat);

    fireEvent.keyDown(chat, { key: 'End' });
    expect(ask.getAttribute('aria-selected')).toBe('true');
    expect(document.activeElement).toBe(ask);

    fireEvent.keyDown(ask, { key: 'ArrowRight' });
    expect(live.getAttribute('aria-selected')).toBe('true');
    expect(document.activeElement).toBe(live);

    fireEvent.keyDown(live, { key: 'ArrowLeft' });
    expect(ask.getAttribute('aria-selected')).toBe('true');
    expect(document.activeElement).toBe(ask);

    fireEvent.keyDown(ask, { key: 'Home' });
    expect(live.getAttribute('aria-selected')).toBe('true');
    expect(document.activeElement).toBe(live);
  });
});
