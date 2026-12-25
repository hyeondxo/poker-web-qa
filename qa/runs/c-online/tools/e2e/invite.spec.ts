import { writeFileSync } from 'node:fs';
import { expect, test } from '@playwright/test';

// 대기실의 초대 주소와 QR 캡처를 E2E_OUT에 남긴다(QR은 qr_check.py가 해독). 초대 주소로 다른 브라우저가 들어와 시작까지 되는지도 본다.
test('초대 주소와 QR', async ({ browser }, info) => {
  const host = await (await browser.newContext({ deviceScaleFactor: 3 })).newPage();
  await host.goto('/');
  await host.getByTestId('tab-new').click();
  await host.getByTestId('nickname-input').fill('방장');
  await host.getByTestId('home-submit').click();
  await expect(host.getByTestId('lobby')).toBeVisible();
  const code = (await host.getByTestId('room-code').innerText()).trim();
  const url = await host.getByTestId('invite-url').evaluate((e) => (e as HTMLInputElement).value ?? e.textContent!.trim());
  const name = `${process.env.E2E_OUT}/../qr-${process.env.QR_NAME}-${info.project.name}`;
  await host.getByTestId('invite-qr').screenshot({ path: `${name}.png` });
  writeFileSync(`${name}.txt`, url);
  expect(url.endsWith(`/t/${code}`)).toBe(true);
  const guest = await (await browser.newContext()).newPage();
  await guest.goto(url);
  await guest.getByTestId('nickname-input').fill('손님');
  await guest.getByTestId('home-submit').click();
  await expect(guest.getByTestId('lobby')).toBeVisible();
  await host.getByTestId('start-button').click();
  await expect(guest.getByTestId('table')).toBeVisible();
  await expect(host.getByTestId('table')).toBeVisible();
});
