export interface Invitation {
  groupId: string;
  secret: string;
}

const PATTERN = /([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\.([A-Za-z0-9_-]{43})\s*$/i;

/** Accepts a whole link, or only the part after the # sign. */
export function parseInvitation(text: string): Invitation | null {
  const match = PATTERN.exec(text);
  return match?.[1] && match[2] ? { groupId: match[1].toLowerCase(), secret: match[2] } : null;
}

const key = (groupId: string) => `invitation:${groupId}`;

/**
 * Remembers a link for the host until the tab is closed, because the backend cannot show it again.
 * The link allows joining only. It is not stored anywhere longer.
 */
export const invitationLinks = {
  read: (groupId: string) => sessionStorage.getItem(key(groupId)),
  save: (groupId: string, url: string) => sessionStorage.setItem(key(groupId), url),
};
