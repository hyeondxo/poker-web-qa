import { render, screen, waitFor } from '@testing-library/react';
import { expect, test, vi } from 'vitest';
import { TestModeBadge } from './TestModeBadge';

const config = (testMode: boolean) =>
  vi.fn<typeof fetch>(() => Promise.resolve(new Response(JSON.stringify({ testMode }))));

test('테스트 모드로 켠 서버면 "테스트 모드"가 보인다', async () => {
  vi.stubGlobal('fetch', config(true));
  render(<TestModeBadge />);

  expect((await screen.findByTestId('test-mode')).textContent).toBe('테스트 모드');
});

test('일반 실행에서는 보이지 않는다', async () => {
  const fetch = config(false);
  vi.stubGlobal('fetch', fetch);
  render(<TestModeBadge />);

  await waitFor(() => {
    expect(fetch).toHaveBeenCalledWith('/api/config');
  });
  expect(screen.queryByTestId('test-mode')).toBeNull();
});
