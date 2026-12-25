import { useState } from 'react';
import { useRoom } from './connection';
import { Lobby } from './Lobby';
import { errorText } from './messages';
import { Table } from './Table';

export function RoomScreen({ code, token }: { code: string; token: string }) {
  const [opened, setOpened] = useState(0);
  return (
    <Seat
      key={opened}
      code={code}
      token={token}
      reopen={() => {
        setOpened(opened + 1);
      }}
    />
  );
}

function Seat({ code, token, reopen }: { code: string; token: string; reopen: () => void }) {
  const room = useRoom(code, token);

  if (room.replaced) {
    return (
      <main className="panel" data-testid="replaced">
        <h1>POKER WEB QA</h1>
        <p role="alert">
          다른 탭에서 이 자리를 열었습니다. 이 탭에서는 행동할 수 없습니다.
        </p>
        <button type="button" data-testid="reopen-here" onClick={reopen}>
          이 탭에서 이어 하기
        </button>
      </main>
    );
  }

  if (room.fatal) {
    return (
      <main className="panel">
        <h1>POKER WEB QA</h1>
        <p className="error" role="alert" data-testid="fatal-error">
          {errorText(room.fatal)}
        </p>
        <a href="/" data-testid="home-link">
          첫 화면으로
        </a>
      </main>
    );
  }
  const { state } = room;
  return (
    <>
      {!room.connected && (
        <p className="offline" role="status" data-testid="offline">
          서버에 연결하는 중입니다…
        </p>
      )}
      {state &&
        (state.started ? (
          <Table
            state={state}
            receivedAt={room.receivedAt}
            rejection={room.rejection}
            send={room.send}
          />
        ) : (
          <Lobby state={state} token={token} />
        ))}
    </>
  );
}
