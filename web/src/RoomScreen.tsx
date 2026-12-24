import { useRoom } from './connection';
import { Lobby } from './Lobby';
import { errorText } from './messages';

export function RoomScreen({ code, token }: { code: string; token: string }) {
  const room = useRoom(code, token);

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
          <main className="panel">
            <p data-testid="game-started">게임이 시작됐습니다. 테이블 화면은 아직 없습니다.</p>
          </main>
        ) : (
          <Lobby state={state} token={token} />
        ))}
    </>
  );
}
