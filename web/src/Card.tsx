const suits: Partial<Record<string, { symbol: string; name: string }>> = {
  s: { symbol: '♠', name: '스페이드' },
  h: { symbol: '♥', name: '하트' },
  d: { symbol: '♦', name: '다이아몬드' },
  c: { symbol: '♣', name: '클럽' },
};

/** `As`, `Td` 같은 카드 한 장. 무늬마다 카드 전체의 색이 다르다. */
export function CardFace({ card, testId }: { card: string; testId?: string }) {
  const rank = card.slice(0, -1) === 'T' ? '10' : card.slice(0, -1);
  const suit = card.slice(-1);
  const info = suits[suit];
  return (
    <span
      className={`card suit-${suit}`}
      role="img"
      aria-label={`${info?.name ?? suit} ${rank}`}
      data-testid={testId}
      data-card={card}
    >
      <b>{rank}</b>
      <i>{info?.symbol}</i>
    </span>
  );
}

export function CardBack({ testId }: { testId?: string }) {
  return <span className="card back" role="img" aria-label="뒷면" data-testid={testId} />;
}
