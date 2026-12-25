import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { expect, test, vi } from 'vitest';
import { App } from './App';
import { fakeSocket, lobbyState } from './testing';

const respond = (status: number, body: object) =>
  vi.fn<typeof fetch>(() => Promise.resolve(new Response(JSON.stringify(body), { status })));

test('첫 화면에 제목과 세 탭이 보인다', () => {
  render(<App />);

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('POKER WEB QA');
  expect(screen.getAllByRole('tab').map((t) => t.textContent)).toEqual([
    '새 토너먼트',
    '바로 시작',
    '코드로 입장',
  ]);
});

test('바로 시작은 quick으로 방을 만들고 토큰을 # 뒤에 둔다', async () => {
  const fetch = respond(200, { code: 'ABC234', seat: 1, token: 'secret' });
  vi.stubGlobal('fetch', fetch);
  const socket = fakeSocket();
  render(<App />);

  fireEvent.click(screen.getByTestId('tab-quick'));
  fireEvent.change(screen.getByTestId('nickname-input'), { target: { value: '하나' } });
  fireEvent.click(screen.getByTestId('home-submit'));

  await waitFor(() => {
    expect(window.location.hash).toBe('#secret');
  });
  expect(window.location.pathname).toBe('/t/ABC234');
  const body = fetch.mock.calls[0]?.[1]?.body as string;
  expect(JSON.parse(body)).toEqual({ nickname: '하나', levelMinutes: 3, quick: true });
  // 토큰은 주소가 아니라 첫 메시지로 보낸다.
  socket().onopen?.();
  expect(socket().url).not.toContain('secret');
  expect(socket().sent).toEqual([{ type: 'hello', token: 'secret' }]);
});

test('거절 코드를 한국어로 보여 준다', async () => {
  vi.stubGlobal('fetch', respond(409, { error: 'DUPLICATE_NICKNAME' }));
  window.history.replaceState(null, '', '/t/ABC234');
  render(<App />);

  fireEvent.change(screen.getByTestId('nickname-input'), { target: { value: '하나' } });
  fireEvent.click(screen.getByTestId('home-submit'));

  const error = await screen.findByTestId('home-error');
  expect(error.textContent).toBe('같은 방에 이미 있는 닉네임입니다.');
});

test('대기실에 자리, 초대 주소, QR 코드, 시작 버튼이 보인다', () => {
  const socket = fakeSocket();
  window.history.replaceState(null, '', '/t/ABC234#secret');
  render(<App />);
  socket().receive(lobbyState());

  expect(screen.getByTestId('lobby-name-2').textContent).toBe('봇1');
  expect(screen.getByTestId('add-bot-3')).toBeTruthy();
  expect(screen.getByTestId('remove-bot-2')).toBeTruthy();
  expect(screen.getByTestId<HTMLInputElement>('invite-url').value).toBe(
    `${window.location.origin}/t/ABC234`,
  );
  expect(screen.getByTestId('invite-qr').tagName).toBe('svg');
  expect(screen.getByTestId<HTMLButtonElement>('start-button').disabled).toBe(false);
});

test('방장이 아니면 시작과 봇 버튼이 없다', () => {
  const socket = fakeSocket();
  window.history.replaceState(null, '', '/t/ABC234#secret');
  render(<App />);
  socket().receive(lobbyState({ host: 2 }));

  expect(screen.queryByTestId('start-button')).toBeNull();
  expect(screen.queryByTestId('add-bot-3')).toBeNull();
});

test('잘못된 토큰은 다시 접속하지 않고 알린다', () => {
  const socket = fakeSocket();
  window.history.replaceState(null, '', '/t/ABC234#secret');
  render(<App />);
  socket().receive({ type: 'error', reason: 'INVALID_TOKEN' });

  expect(screen.getByTestId('fatal-error').textContent).toBe('이 자리의 링크가 올바르지 않습니다.');
});

test('닉네임은 코드 포인트로 10자까지 들어간다', () => {
  render(<App />);
  const input = screen.getByTestId<HTMLInputElement>('nickname-input');
  const type = (value: string) => fireEvent.change(input, { target: { value } });

  // maxLength는 UTF-16 단위라 이모지를 5개에서 막는다.
  expect(input.getAttribute('maxlength')).toBeNull();
  type('😀'.repeat(10));
  expect(input.value).toBe('😀'.repeat(10));
  // 가득 찬 뒤에는 더 들어가지 않는다.
  type('a' + '😀'.repeat(10));
  expect(input.value).toBe('😀'.repeat(10));
  type('');
  type('가'.repeat(12));
  expect(input.value).toBe('가'.repeat(10));
});

test('글자를 조합하는 동안에는 자르지 않고 끝나면 자른다', () => {
  render(<App />);
  const input = screen.getByTestId<HTMLInputElement>('nickname-input');

  fireEvent.compositionStart(input);
  fireEvent.input(input, { target: { value: '가'.repeat(10) + 'ㄴ' }, isComposing: true });
  expect(input.value).toBe('가'.repeat(10) + 'ㄴ');
  fireEvent.compositionEnd(input);
  expect(input.value).toBe('가'.repeat(10));
});

test('저장 결과를 알 수 없으면 거절이 아니라 모른다고 알린다', async () => {
  vi.stubGlobal('fetch', respond(500, { error: 'RESULT_UNKNOWN' }));
  render(<App />);

  fireEvent.change(screen.getByTestId('nickname-input'), { target: { value: '하나' } });
  fireEvent.click(screen.getByTestId('home-submit'));

  const error = await screen.findByTestId('home-error');
  expect(error.textContent).toBe(
    '서버가 처리 결과를 확인하지 못했습니다. 처리됐을 수도 있으니 잠시 뒤에 확인해 주세요.',
  );
});

test('ping에 답하고, 다시 접속할 때 받은 번호를 보낸다', () => {
  vi.useFakeTimers();
  const socket = fakeSocket();
  window.history.replaceState(null, '', '/t/ABC234#secret');
  render(<App />);
  const first = socket();
  first.onopen?.();
  first.receive({ type: 'welcome', order: 77 });
  first.receive({ type: 'ping' });
  expect(first.sent.at(-1)).toEqual({ type: 'pong' });

  // 15초 동안 아무것도 오지 않으면 다시 접속한다.
  act(() => {
    vi.advanceTimersByTime(16_000);
  });
  const second = socket();
  expect(second).not.toBe(first);
  second.onopen?.();
  expect(second.sent).toEqual([{ type: 'hello', token: 'secret', order: 77 }]);
  vi.useRealTimers();
});

test('밀려난 탭은 안내를 보이고 스스로 다시 접속하지 않으며, 누르면 새 탭처럼 접속한다', () => {
  vi.useFakeTimers();
  const socket = fakeSocket();
  window.history.replaceState(null, '', '/t/ABC234#secret');
  render(<App />);
  const first = socket();
  first.onopen?.();
  first.receive({ type: 'welcome', order: 77 });
  first.receive({ type: 'replaced' });
  act(() => {
    vi.advanceTimersByTime(60_000);
  });

  expect(screen.getByTestId('replaced')).toBeTruthy();
  expect(socket()).toBe(first);
  fireEvent.click(screen.getByTestId('reopen-here'));
  socket().onopen?.();
  expect(socket().sent).toEqual([{ type: 'hello', token: 'secret' }]);
  vi.useRealTimers();
});

test('서버에 정한 주소가 있으면 초대 주소와 QR이 그 주소다', async () => {
  vi.stubGlobal('fetch', respond(200, { testMode: false, publicUrl: 'http://192.168.0.10:8080' }));
  const socket = fakeSocket();
  window.history.replaceState(null, '', '/t/ABC234#secret');
  render(<App />);
  socket().receive(lobbyState());

  await waitFor(() => {
    expect(screen.getByTestId<HTMLInputElement>('invite-url').value).toBe(
      'http://192.168.0.10:8080/t/ABC234',
    );
  });
});
