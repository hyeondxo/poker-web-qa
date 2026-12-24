import { useEffect, useState } from 'react';

/** 주소 `/t/<방 코드>#<토큰>`. 토큰은 서버의 기록에 남지 않게 `#` 뒤에만 둔다. */
export interface Route {
  code: string | null;
  token: string | null;
}

export function parseRoute(pathname: string, hash: string): Route {
  const code = /^\/t\/([A-Za-z0-9]+)\/?$/.exec(pathname)?.[1]?.toUpperCase() ?? null;
  return { code, token: code && hash.length > 1 ? hash.slice(1) : null };
}

const current = () => parseRoute(window.location.pathname, window.location.hash);

export function navigate(path: string): void {
  window.history.pushState(null, '', path);
  window.dispatchEvent(new PopStateEvent('popstate'));
}

export function useRoute(): Route {
  const [route, setRoute] = useState(current);
  useEffect(() => {
    const update = () => {
      setRoute(current());
    };
    window.addEventListener('popstate', update);
    window.addEventListener('hashchange', update);
    return () => {
      window.removeEventListener('popstate', update);
      window.removeEventListener('hashchange', update);
    };
  }, []);
  return route;
}
