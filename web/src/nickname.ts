/** 닉네임의 글자 수는 서버(`Room.join`)처럼 유니코드 코드 포인트로 센다. 입력 칸의 `maxLength`는 UTF-16 단위라 쓰지 않는다. */
const MAX = 10;

const leading = (value: string) => /^\s*/.exec(value)?.[0] ?? '';

/** 서버가 빼는 앞의 빈칸은 세지 않는다. */
const length = (value: string) => Array.from(value.slice(leading(value).length)).length;

export function clipNickname(value: string): string {
  const head = leading(value);
  return head + Array.from(value.slice(head.length)).slice(0, MAX).join('');
}

/** 가득 찬 칸에는 더 넣지 않고, 긴 글을 붙여 넣으면 앞의 10자만 둔다. */
export function limitNickname(previous: string, next: string): string {
  if (length(next) <= MAX) return next;
  return length(previous) === MAX ? previous : clipNickname(next);
}
