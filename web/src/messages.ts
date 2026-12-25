/** 서버의 거절 코드를 화면에 보일 말로 바꾼다. */
const texts: Partial<Record<string, string>> = {
  BAD_REQUEST: '요청의 형식이 잘못됐습니다.',
  INVALID_LEVEL: '레벨 시간은 1·3·5분 가운데 고릅니다.',
  INVALID_NICKNAME: '닉네임은 보이는 글자가 있는 1~10자입니다.',
  INVALID_TOKEN: '이 자리의 링크가 올바르지 않습니다.',
  NOT_HOST: '방장만 할 수 있습니다.',
  ROOM_NOT_FOUND: '없는 방입니다.',
  DUPLICATE_NICKNAME: '같은 방에 이미 있는 닉네임입니다.',
  ROOM_FULL: '자리가 없습니다.',
  ALREADY_STARTED: '이미 시작한 방입니다.',
  NOT_ENOUGH_PLAYERS: '2명 이상이어야 시작합니다.',
  NOT_BOT: '봇이 아닌 자리입니다.',
  TOO_LATE: '이미 끝난 차례입니다.',
  NOT_YOUR_TURN: '내 차례가 아닙니다.',
  ILLEGAL_ACTION: '지금 할 수 없는 행동입니다.',
  INSUFFICIENT_CHIPS: '가진 칩보다 많습니다.',
  BELOW_MINIMUM: '최소 금액보다 적습니다.',
  REPLACED_TAB: '다른 탭에서 연 자리입니다.',
  RESULT_UNKNOWN:
    '서버가 처리 결과를 확인하지 못했습니다. 처리됐을 수도 있으니 잠시 뒤에 확인해 주세요.',
};

export const errorText = (code: string): string => texts[code] ?? `처리하지 못했습니다(${code}).`;

export const serverDownText = '서버에 연결하지 못했습니다. 잠시 뒤에 다시 해 보세요.';
