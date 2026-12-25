import { useEffect, useRef, useState } from 'react';
import { usePreAction } from './preAction';
import { PreActions } from './PreActions';
import { clamp, presetAmount, type Preset } from './betSizing';
import { chips, type Money } from './format';
import { errorText } from './messages';
import type { AmountRange, GameState, Legal } from './types';

export interface Actions {
  /** 지금 상태를 받은 때. 새 상태가 오면 버튼을 다시 누를 수 있다. */
  receivedAt: number;
  rejection: { reason: string; id: number } | null;
  send: (message: object) => void;
}

const presets: { id: Preset; label: string; testId: string }[] = [
  { id: 'min', label: '최소', testId: 'preset-min' },
  { id: 'half', label: '1/2', testId: 'preset-half' },
  { id: 'threeQuarter', label: '3/4', testId: 'preset-three-quarter' },
  { id: 'pot', label: '팟', testId: 'preset-pot' },
  { id: 'allIn', label: '올인', testId: 'preset-all-in' },
];

interface TurnProps {
  state: GameState;
  legal: Legal;
  disabled: boolean;
  act: (action: string, amount?: number) => void;
  money: Money;
}

/** 내 차례의 버튼. 차례마다 새로 만들어 금액이 최소에서 시작한다. */
function Turn({ state, legal, disabled, act, money }: TurnProps) {
  const hand = state.hand;
  const me = state.seats.find((s) => s.seat === state.you);
  const range: AmountRange | null = legal.bet ?? legal.raiseTo;
  const [text, setText] = useState(() => String(range?.min ?? 0));
  const typed = /^\d+$/.test(text) ? Number(text) : NaN;
  const valid = range !== null && typed >= range.min && typed <= range.max;
  const call = legal.callTo === null ? null : legal.callTo - (me?.bet ?? 0);
  const verb = legal.bet ? 'bet' : 'raise';

  const keys = useRef<Record<string, (() => void) | null>>({});
  useEffect(() => {
    keys.current = {
      F1: legal.fold && !legal.check ? () => { act('fold'); } : null,
      F2: legal.check
        ? () => { act('check'); }
        : legal.callTo === null
          ? null
          : () => { act('call'); },
      F3: valid ? () => { act(verb, typed); } : null,
    };
  });
  useEffect(() => {
    const press = (event: KeyboardEvent) => {
      if (!['F1', 'F2', 'F3'].includes(event.key)) return;
      if (event.ctrlKey || event.metaKey || event.altKey || event.shiftKey) return;
      event.preventDefault();
      // 누르고 있어 반복되는 입력이 다음 차례의 행동이 되지 않게 한다.
      if (!event.repeat) keys.current[event.key]?.();
    };
    window.addEventListener('keydown', press);
    return () => {
      window.removeEventListener('keydown', press);
    };
  }, []);

  const set = (amount: number) => {
    if (range) setText(String(clamp(amount, range)));
  };
  const step = (sign: number) => {
    if (range) set((Number.isNaN(typed) ? range.min : typed) + sign * (hand?.bigBlind ?? 1));
  };

  return (
    <>
      {range && hand && (
        <div className="sizing">
          <div className="presets">
            {presets.map(({ id, label, testId }) => (
              <button
                key={id}
                type="button"
                data-testid={testId}
                disabled={disabled}
                onClick={() => {
                  set(
                    presetAmount(id, {
                      range,
                      pot: hand.pot,
                      myBet: me?.bet ?? 0,
                      callTo: legal.callTo,
                    }),
                  );
                }}
              >
                {label}
              </button>
            ))}
          </div>
          <div className="slide">
            <button
              type="button"
              aria-label="줄이기"
              data-testid="amount-minus"
              disabled={disabled}
              onClick={() => {
                step(-1);
              }}
            >
              −
            </button>
            <input
              type="range"
              aria-label="금액 슬라이더"
              data-testid="amount-slider"
              min={range.min}
              max={range.max}
              value={Number.isNaN(typed) ? range.min : typed}
              disabled={disabled}
              onChange={(e) => {
                setText(e.target.value);
              }}
            />
            <button
              type="button"
              aria-label="늘리기"
              data-testid="amount-plus"
              disabled={disabled}
              onClick={() => {
                step(1);
              }}
            >
              +
            </button>
            <input
              type="text"
              inputMode="numeric"
              aria-label="금액"
              data-testid="amount-input"
              data-min={range.min}
              data-max={range.max}
              value={text}
              disabled={disabled}
              onChange={(e) => {
                setText(e.target.value.replace(/\D/g, ''));
              }}
              onBlur={() => {
                set(Number.isNaN(typed) ? range.min : typed);
              }}
            />
          </div>
          {!valid && (
            <p className="error" data-testid="amount-hint">
              {chips(range.min)}~{chips(range.max)} 사이로 넣으세요.
            </p>
          )}
        </div>
      )}
      <div className="buttons">
        {legal.fold && !legal.check && (
          <button
            type="button"
            data-testid="action-fold"
            disabled={disabled}
            onClick={() => {
              act('fold');
            }}
          >
            <kbd>F1</kbd>
            <span>폴드</span>
          </button>
        )}
        {legal.check ? (
          <button
            type="button"
            data-testid="action-check"
            disabled={disabled}
            onClick={() => {
              act('check');
            }}
          >
            <kbd>F2</kbd>
            <span>체크</span>
          </button>
        ) : (
          call !== null && (
            <button
              type="button"
              data-testid="action-call"
              disabled={disabled}
              onClick={() => {
                act('call');
              }}
            >
              <kbd>F2</kbd>
              <span>콜{call >= (me?.stack ?? 0) && ' (올인)'}</span>
              <b>{money(call)}</b>
            </button>
          )
        )}
        {range && (
          <button
            type="button"
            data-testid={`action-${verb}`}
            disabled={disabled || !valid}
            onClick={() => {
              act(verb, typed);
            }}
          >
            <kbd>F3</kbd>
            <span>
              {verb === 'bet' ? '벳' : '레이즈'}
              {valid && typed === range.max && ' (올인)'}
            </span>
            <b>{valid ? money(typed) : '-'}</b>
          </button>
        )}
      </div>
    </>
  );
}

export function ActionBar({
  state,
  receivedAt,
  rejection,
  send,
  money = chips,
}: Actions & { state: GameState; money?: Money }) {
  // 보낸 뒤에 새 상태나 거절이 오기 전까지는 다시 보내지 않는다.
  const marker = `${String(receivedAt)}:${String(rejection?.id ?? 0)}`;
  const [sent, setSent] = useState<string | null>(null);
  const sentRef = useRef<string | null>(null);
  const { hand } = state;
  const legal = hand?.legal;
  const act = (action: string, amount?: number) => {
    if (!hand || sentRef.current === marker) return;
    sentRef.current = marker;
    setSent(marker);
    send({ type: 'act', hand: hand.number, turn: hand.turn, action, amount });
  };
  const preAction = usePreAction(state, sent === marker, act);

  return (
    <div className="actions" data-testid="action-bar">
      {rejection && (
        <p className="error" role="alert" data-testid="rejection" data-reason={rejection.reason}>
          {errorText(rejection.reason)}
        </p>
      )}
      {state.seats.some((s) => s.seat === state.you && s.away) && !state.finished && !state.aborted && (
        <div className="away">
          <p>자리 비움입니다. 차례가 오면 바로 체크하거나 폴드합니다.</p>
          <button
            type="button"
            data-testid="return-button"
            onClick={() => {
              send({ type: 'return' });
            }}
          >
            돌아오기
          </button>
        </div>
      )}
      {hand && legal && (
        <Turn
          key={`${String(hand.number)}:${String(hand.turn)}`}
          state={state}
          legal={legal}
          disabled={sent === marker}
          act={act}
          money={money}
        />
      )}
      {preAction && <PreActions {...preAction} money={money} />}
    </div>
  );
}
