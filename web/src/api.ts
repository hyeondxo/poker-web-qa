import { errorText, serverDownText } from './messages';

export interface Ticket {
  code: string;
  seat: number;
  token: string;
}

/** 실패하면 화면에 보일 글을 담은 Error를 던진다. 저장 결과를 모를 때의 500은 JSON이 아니다. */
async function post<T>(path: string, body: unknown): Promise<T> {
  let response: Response;
  let json: unknown;
  try {
    response = await fetch(path, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    });
    json = await response.json();
  } catch {
    throw new Error(serverDownText);
  }
  if (!response.ok) {
    throw new Error(errorText((json as { error: string }).error));
  }
  return json as T;
}

export const createRoom = (nickname: string, levelMinutes: number, quick: boolean) =>
  post<Ticket>('/api/rooms', { nickname, levelMinutes, quick });

export const joinRoom = (code: string, nickname: string) =>
  post<Ticket>(`/api/rooms/${encodeURIComponent(code)}/join`, { nickname });

export type LobbyCommand =
  { type: 'addBot' } | { type: 'removeBot'; seat: number } | { type: 'start' } | { type: 'leave' };

export const sendCommand = (code: string, token: string, command: LobbyCommand) =>
  post<object>(`/api/rooms/${encodeURIComponent(code)}/commands`, { token, ...command });
