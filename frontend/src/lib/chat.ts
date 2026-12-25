export type ChatEntry = {
  id?: number | null;
  matchId?: string;
  userId?: number;
  name?: string;
  text: string;
  createdAt?: string;
};

/** Merges chat history and live messages, deduped by id and ordered oldest first. */
export function mergeChatMessages(
  existing: ChatEntry[],
  incoming: ChatEntry[],
): ChatEntry[] {
  const seenIds = new Set<number>();
  const seenFallback = new Set<string>();
  const merged: ChatEntry[] = [];

  for (const message of [...existing, ...incoming]) {
    if (message.id !== undefined && message.id !== null) {
      if (seenIds.has(message.id)) {
        continue;
      }
      seenIds.add(message.id);
    } else {
      const key = `${message.userId ?? ''}|${message.createdAt ?? ''}|${message.text}`;
      if (seenFallback.has(key)) {
        continue;
      }
      seenFallback.add(key);
    }
    merged.push(message);
  }

  merged.sort((a, b) => {
    if (a.id !== undefined && a.id !== null && b.id !== undefined && b.id !== null) {
      return a.id - b.id;
    }
    if (a.createdAt && b.createdAt) {
      return a.createdAt.localeCompare(b.createdAt);
    }
    return 0;
  });

  return merged;
}

export function formatChatTime(createdAt?: string): string {
  if (!createdAt) {
    return '';
  }
  const match = /T(\d{2}:\d{2})/.exec(createdAt);
  if (match) {
    return match[1];
  }
  const date = new Date(createdAt);
  if (Number.isNaN(date.getTime())) {
    return '';
  }
  return date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}
