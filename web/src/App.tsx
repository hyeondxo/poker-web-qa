import { Home } from './Home';
import { RoomScreen } from './RoomScreen';
import { useRoute } from './route';

export function App() {
  const { code, token } = useRoute();
  if (code && token) {
    return <RoomScreen key={`${code}#${token}`} code={code} token={token} />;
  }
  return <Home key={code ?? ''} code={code} />;
}
