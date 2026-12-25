import { useEffect, useState } from 'react';

/** 서버가 켜진 방식 */
export interface ServerConfig {
  /** 시나리오를 재생하는 테스트 모드인지 */
  testMode: boolean;
  /** 초대 링크와 QR에 쓸 주소(예: `http://192.168.0.10:8080`). 정하지 않았으면 `null`이다. */
  publicUrl: string | null;
}

/** `/api/config`를 한 번 읽는다. 읽기 전이나 읽지 못하면 `null`이다. */
export function useServerConfig(): ServerConfig | null {
  const [config, setConfig] = useState<ServerConfig | null>(null);
  useEffect(() => {
    let stopped = false;
    fetch('/api/config')
      .then((response) => response.json() as Promise<ServerConfig>)
      .then((read) => {
        if (!stopped) setConfig(read);
      })
      .catch(() => undefined);
    return () => {
      stopped = true;
    };
  }, []);
  return config;
}
