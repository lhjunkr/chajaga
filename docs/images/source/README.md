# README 그림 원본

| 원본 | 만들어지는 파일 (`docs/images/`) | README 위치 |
|---|---|---|
| `flow.html` | `flow.png`, `flow-dark.png` | 동작 과정 |
| `runtime.html` | `runtime.png`, `runtime-dark.png` | 실행 환경 |
| `clients.html` | `clients.png`, `clients-dark.png` | 웹과 앱 구조 |

`style.css`(색 · 글꼴 · 상자)와 `draw.js`(화살표 · 선)는 세 그림이 함께 쓴다. 글꼴은 서비스 화면과 같은 Pretendard 파일을 쓴다.

## 다시 만드는 방법

Node.js 22 이상과 크롬이 필요하다. HTML을 고친 뒤 리포 맨 위 폴더에서 실행하면 PNG 여섯 장이 새로 만들어진다.

```bash
node docs/images/source/render.mjs
```

- 크롬이 다른 곳에 있으면 `CHROME` 환경변수에 실행 파일 위치를 넣는다.
- 먼저 눈으로 보려면 HTML을 크롬으로 연다. 주소 끝에 `?theme=dark`를 붙이면 어두운 화면용이 나온다.
- 너비 960px을 2배 해상도(1920px)로 내보낸다. 파일은 한 장에 500KB 이하로 유지한다.
- 서버 IP, 키, 내부 주소, 비공개 저장소 이름은 넣지 않는다.
