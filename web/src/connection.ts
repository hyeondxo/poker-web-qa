import { useCallback, useEffect, useRef, useState } from 'react';
import { createPresenter, type Shown } from './replay';
import type { GameState, ServerMessage } from './types';

export interface Rejection {
  reason: string;
  /** 같은 이유로 다시 거절돼도 화면이 알 수 있게 하는 번호 */
  id: number;
}

export interface Room {
  state: GameState | null;
  /** 지금 상태를 받은 때. 남은 레벨 시간을 세는 기준이다. */
  receivedAt: number;
  connected: boolean;
  /** 다시 접속해도 소용없는 오류 */
  fatal: string | null;
  /** 같은 자리를 다른 탭에서 열어 이 탭이 물러남. 스스로 다시 접속하지 않는다. */
  replaced: boolean;
  rejection: Rejection | null;
  send: (message: object) => void;
}

const SILENCE_MS = 15_000;

/**
 * 한 자리의 WebSocket. 토큰은 첫 메시지(hello)에 넣고, 끊기면 스스로 다시 접속한다.
 * 서버는 5초마다 ping을 보낸다. 답을 하고, 15초 동안 아무것도 오지 않으면 다시 접속한다.
 * 방이나 토큰이 바뀌면 이 훅을 쓰는 컴포넌트를 새로 만들어야 한다(key).
 */
export function useRoom(code: string, token: string): Room {
  const [snapshot, setSnapshot] = useState<Shown | null>(null);
  const [connected, setConnected] = useState(false);
  const [fatal, setFatal] = useState<string | null>(null);
  const [replaced, setReplaced] = useState(false);
  const [rejection, setRejection] = useState<Rejection | null>(null);
  const socket = useRef<WebSocket | null>(null);

  useEffect(() => {
    let stopped = false;
    let retry: ReturnType<typeof setTimeout> | undefined;
    let delay = 500;
    let rejections = 0;
    // 서버가 이 탭에 준 번호. 다시 접속할 때 보내 뒤에 연 탭을 밀어내지 않는다.
    let order: number | undefined;
    let silence: ReturnType<typeof setTimeout> | undefined;
    const presenter = createPresenter((shown) => {
      setSnapshot(shown);
      setRejection(null);
    });

    const connect = () => {
      const scheme = window.location.protocol === 'https:' ? 'wss' : 'ws';
      const ws = new WebSocket(`${scheme}://${window.location.host}/ws/rooms/${code}`);
      socket.current = ws;
      const lost = () => {
        clearTimeout(silence);
        if (stopped || socket.current !== ws) return;
        socket.current = null;
        setConnected(false);
        retry = setTimeout(connect, delay);
        delay = Math.min(delay * 2, 3000);
      };
      const listen = () => {
        clearTimeout(silence);
        silence = setTimeout(() => {
          lost();
          ws.close();
        }, SILENCE_MS);
      };
      ws.onopen = () => {
        ws.send(JSON.stringify({ type: 'hello', token, order }));
        listen();
      };
      ws.onmessage = (event: MessageEvent<string>) => {
        if (socket.current !== ws) return;
        listen();
        const message = JSON.parse(event.data) as ServerMessage;
        if (message.type === 'ping') {
          ws.send(JSON.stringify({ type: 'pong' }));
        } else if (message.type === 'welcome') {
          order = message.order;
        } else if (message.type === 'replaced') {
          stopped = true;
          clearTimeout(silence);
          setReplaced(true);
          ws.close();
        } else if (message.type === 'state') {
          delay = 500;
          setConnected(true);
          presenter.push({ state: message, receivedAt: Date.now() });
        } else if (message.type === 'rejected') {
          rejections += 1;
          setRejection({ reason: message.reason, id: rejections });
        } else {
          stopped = true;
          setFatal(message.reason);
        }
      };
      ws.onclose = lost;
    };
    connect();

    return () => {
      stopped = true;
      clearTimeout(retry);
      clearTimeout(silence);
      presenter.dispose();
      socket.current?.close();
    };
  }, [code, token]);

  const send = useCallback((message: object) => {
    if (socket.current?.readyState === WebSocket.OPEN) {
      socket.current.send(JSON.stringify(message));
    }
  }, []);

  return {
    state: snapshot?.state ?? null,
    receivedAt: snapshot?.receivedAt ?? 0,
    connected,
    fatal,
    replaced,
    rejection,
    send,
  };
}
