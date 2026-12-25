import { QRCodeSVG } from 'qrcode.react';
import { useState } from 'react';
import { sendCommand, type LobbyCommand } from './api';
import { useServerConfig } from './config';
import { navigate } from './route';
import type { GameState } from './types';

const seatNumbers = [1, 2, 3, 4, 5, 6];

export function Lobby({ state, token }: { state: GameState; token: string }) {
  const [error, setError] = useState<string | null>(null);
  const [copied, setCopied] = useState<string | null>(null);
  const host = state.host === state.you;
  const config = useServerConfig();
  // 토큰이 없는 주소. 받은 사람은 자기 닉네임으로 새 자리에 앉는다. 서버에 정한 주소가 있으면 그것을 쓴다.
  const invite = `${config?.publicUrl ?? window.location.origin}/t/${state.code}`;

  const run = (command: LobbyCommand, then?: () => void) => {
    setError(null);
    sendCommand(state.code, token, command).then(then, (failure: unknown) => {
      setError(failure instanceof Error ? failure.message : String(failure));
    });
  };

  const copy = () => {
    // http 주소에서는 클립보드를 쓸 수 없을 수 있다.
    const written = 'clipboard' in navigator ? navigator.clipboard.writeText(invite) : null;
    const failed = () => {
      setCopied('복사하지 못했습니다. 아래 주소를 직접 복사하세요.');
    };
    if (written) {
      written.then(() => {
        setCopied('초대 링크를 복사했습니다.');
      }, failed);
    } else {
      failed();
    }
  };

  return (
    <main className="panel lobby" data-testid="lobby">
      <h1>POKER WEB QA</h1>
      <p>
        방 코드 <b data-testid="room-code">{state.code}</b> · 레벨 {state.levelMinutes}분
      </p>
      <ul>
        {seatNumbers.map((number) => {
          const seat = state.seats.find((s) => s.seat === number);
          return (
            <li key={number} className="row" data-testid={`lobby-seat-${String(number)}`}>
              <span>
                {number}번{' '}
                {seat ? (
                  <b data-testid={`lobby-name-${String(number)}`}>{seat.nickname}</b>
                ) : (
                  <i>빈자리</i>
                )}
                {seat?.seat === state.you && <em> (나)</em>}
                {seat?.seat === state.host && <em> · 방장</em>}
              </span>
              {host && !seat && (
                <button
                  type="button"
                  data-testid={`add-bot-${String(number)}`}
                  onClick={() => {
                    run({ type: 'addBot' });
                  }}
                >
                  봇 추가
                </button>
              )}
              {host && seat?.bot && (
                <button
                  type="button"
                  data-testid={`remove-bot-${String(number)}`}
                  onClick={() => {
                    run({ type: 'removeBot', seat: number });
                  }}
                >
                  빼기
                </button>
              )}
            </li>
          );
        })}
      </ul>

      <section className="invite">
        <QRCodeSVG value={invite} size={140} marginSize={2} data-testid="invite-qr" />
        <div>
          <button type="button" data-testid="copy-invite" onClick={copy}>
            초대 링크 복사
          </button>
          <input
            data-testid="invite-url"
            readOnly
            value={invite}
            aria-label="초대 주소"
            onFocus={(e) => {
              e.target.select();
            }}
          />
          {copied && <p data-testid="copy-result">{copied}</p>}
        </div>
      </section>

      {host ? (
        <button
          type="button"
          className="primary"
          data-testid="start-button"
          disabled={state.seats.length < 2}
          onClick={() => {
            run({ type: 'start' });
          }}
        >
          시작{state.seats.length < 2 && ' (2명 이상)'}
        </button>
      ) : (
        <p data-testid="waiting-host">방장이 시작하기를 기다립니다.</p>
      )}
      <button
        type="button"
        data-testid="leave-button"
        onClick={() => {
          run({ type: 'leave' }, () => {
            navigate('/');
          });
        }}
      >
        나가기
      </button>
      {error && (
        <p className="error" role="alert" data-testid="lobby-error">
          {error}
        </p>
      )}
    </main>
  );
}
