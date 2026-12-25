import { useServerConfig } from './config';

/** 테스트 모드로 켠 서버면 어느 화면에서나 보인다. */
export function TestModeBadge() {
  return useServerConfig()?.testMode ? (
    <p className="test-mode" data-testid="test-mode">
      테스트 모드
    </p>
  ) : null;
}
