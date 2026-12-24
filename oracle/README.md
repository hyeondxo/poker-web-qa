# oracle

2026년 4월에 만든 TypeScript 족보 평가기입니다. 새로 만들 Scala 평가기의 답을 대조하는 용도로만 씁니다.

- 깃 이력 없이 코드만 가져왔습니다. `docs/CHANGES.md`에 나오는 커밋 번호는 이 저장소에 없습니다.
- 가져온 뒤 코드와 테스트, `package.json`을 고치지 않았습니다. 이 README를 새로 썼고, 개발 도구의 알려진 취약점을 줄이려고 `pnpm-lock.yaml`만 갱신했습니다.
- 남은 취약점은 vitest를 4 이상으로 올려야 없어집니다. 테스트를 돌릴 때만 쓰는 도구라 그대로 두었습니다.
- `docs/`의 로드맵은 4월 당시의 계획입니다. 지금의 계획은 [설계서](../docs/design.md)에 있습니다.

```bash
pnpm install --frozen-lockfile
pnpm test
```
