import { useState, type SubmitEvent } from 'react';
import { createRoom, joinRoom, type Ticket } from './api';
import { clipNickname, limitNickname } from './nickname';
import { navigate } from './route';

type Tab = 'new' | 'quick' | 'join';

const tabs: { id: Tab; label: string; submit: string }[] = [
  { id: 'new', label: '새 토너먼트', submit: '방 만들기' },
  { id: 'quick', label: '바로 시작', submit: '혼자 바로 시작' },
  { id: 'join', label: '코드로 입장', submit: '입장' },
];

/** 첫 화면. `code`가 있으면 초대 링크로 들어온 것이라 닉네임만 받는다. */
export function Home({ code: invited }: { code: string | null }) {
  const [tab, setTab] = useState<Tab>('new');
  const [nickname, setNickname] = useState('');
  const [minutes, setMinutes] = useState(3);
  const [code, setCode] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const active: Tab = invited ? 'join' : tab;

  const enter = (ticket: Ticket) => {
    navigate(`/t/${ticket.code}#${ticket.token}`);
  };

  const submit = (event: SubmitEvent) => {
    event.preventDefault();
    setBusy(true);
    setError(null);
    const request =
      active === 'join'
        ? joinRoom(invited ?? code.trim().toUpperCase(), nickname)
        : createRoom(nickname, minutes, active === 'quick');
    void request.then(enter, (failure: unknown) => {
      setError(failure instanceof Error ? failure.message : String(failure));
      setBusy(false);
    });
  };

  return (
    <main className="panel">
      <h1>POKER WEB QA</h1>
      {invited ? (
        <p className="invited">
          <b data-testid="invite-code">{invited}</b> 방에 들어갑니다
        </p>
      ) : (
        <div className="tabs" role="tablist">
          {tabs.map(({ id, label }) => (
            <button
              key={id}
              type="button"
              role="tab"
              aria-selected={tab === id}
              data-testid={`tab-${id}`}
              onClick={() => {
                setTab(id);
                setError(null);
              }}
            >
              {label}
            </button>
          ))}
        </div>
      )}
      <form onSubmit={submit}>
        <label className="row">
          <span>닉네임</span>
          <input
            data-testid="nickname-input"
            value={nickname}
            required
            autoComplete="nickname"
            placeholder="1~10자"
            onChange={(e) => {
              const next = e.target.value;
              // 한글처럼 조합하는 중에 자르면 글자가 깨지므로 조합이 끝난 뒤에 자른다.
              const composing = (e.nativeEvent as InputEvent).isComposing;
              setNickname((previous) => (composing ? next : limitNickname(previous, next)));
            }}
            onCompositionEnd={(e) => {
              const next = e.currentTarget.value;
              setNickname(clipNickname(next));
            }}
          />
        </label>
        {active === 'join' && !invited && (
          <label className="row">
            <span>방 코드</span>
            <input
              data-testid="code-input"
              value={code}
              maxLength={6}
              required
              autoCapitalize="characters"
              onChange={(e) => {
                setCode(e.target.value.toUpperCase());
              }}
            />
          </label>
        )}
        {active !== 'join' && (
          <>
            <div className="row">
              <span>인원</span>
              <b>{active === 'quick' ? '나와 봇 3명' : '2~6명'}</b>
            </div>
            <div className="row">
              <span>시작 칩</span>
              <b>3,000</b>
            </div>
            <label className="row">
              <span>레벨 시간</span>
              <select
                data-testid="level-select"
                value={minutes}
                onChange={(e) => {
                  setMinutes(Number(e.target.value));
                }}
              >
                <option value={1}>1분</option>
                <option value={3}>3분</option>
                <option value={5}>5분</option>
              </select>
            </label>
            {active === 'new' && (
              <div className="row">
                <span>빈자리</span>
                <b>대기실에서 봇 추가</b>
              </div>
            )}
          </>
        )}
        <button type="submit" className="primary" data-testid="home-submit" disabled={busy}>
          {tabs.find((t) => t.id === active)?.submit}
        </button>
        {error && (
          <p className="error" role="alert" data-testid="home-error">
            {error}
          </p>
        )}
        {invited && (
          <a href="/" data-testid="home-link">
            첫 화면으로
          </a>
        )}
      </form>
    </main>
  );
}
