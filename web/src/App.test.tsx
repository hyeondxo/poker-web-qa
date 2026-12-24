import { render, screen } from '@testing-library/react';
import { expect, test } from 'vitest';
import { App } from './App';

test('첫 화면에 제목이 보인다', () => {
  render(<App />);

  const title = screen.getByRole('heading', { level: 1 });
  expect(title.textContent).toBe('POKER WEB QA');
});
