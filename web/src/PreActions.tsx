import type { Money } from './format';
import type { Choice, PreActionProps } from './preAction';

export function PreActions({ selected, call, pick, money }: PreActionProps & { money: Money }) {
  const button = (choice: Choice, testId: string, label: string) => (
    <button
      type="button"
      data-testid={testId}
      aria-pressed={selected === choice}
      onClick={() => {
        pick(selected === choice ? null : choice);
      }}
    >
      {label}
    </button>
  );
  return (
    <div className="pre" data-testid="pre-actions">
      {button('fold', 'pre-fold', '폴드')}
      {button('checkFold', 'pre-check-fold', '체크/폴드')}
      {call > 0 && button('call', 'pre-call', `콜 (${money(call)})`)}
    </div>
  );
}
