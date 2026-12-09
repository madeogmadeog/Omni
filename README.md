# 다봐 뷰어 · AllDoc Viewer

어떤 문서 파일이든 안드로이드 폰 안에서 바로 펼쳐 보는 **오프라인 만능 문서 뷰어**입니다.
PDF·한글(HWP/HWPX)·Word·Excel·PowerPoint·EPUB·텍스트/코드·이미지·ZIP까지, 외부 앱이나 인터넷 없이
기기에서 직접 파싱해 렌더링합니다. (문서 수정 기능은 없습니다 — 보기 전용)

- 패키지: `com.pickle.alldocviewer`
- 최소 지원: Android 8.0 (API 26) · 대상: Android 15 (API 35)
- UI: Kotlin + Jetpack Compose + Material 3, 라이트/다크 모드, 폴더블·태블릿 대응

## 지원 형식

| 형식 | 처리 방식 |
|---|---|
| PDF | Android `PdfRenderer`로 페이지 렌더링, 핀치 줌·팬, 페이지 점프, **야간 반전** |
| HWPX | ZIP 내 `Contents/section*.xml`의 문단·표·줄바꿈 파싱 → HTML |
| HWP 5.0 | OLE2 → `FileHeader` 압축 플래그 → `BodyText/Section*` zlib 해제 → HWP 레코드(`PARA_TEXT`) 파싱 |
| DOCX | `word/document.xml`의 제목·문단·표·목록 → HTML |
| DOC (97–2003) | OLE2 `WordDocument` + 조각 테이블(CLX/PlcPcd)로 본문 추출 |
| XLSX | `workbook.xml` + 시트·공유 문자열·날짜 서식 → 시트 탭 + 스크롤 표 |
| XLS (BIFF8) | OLE2 `Workbook`의 레코드(SST·LABELSST·RK·MULRK·FORMULA) 파싱 |
| PPTX | 슬라이드별 카드 레이아웃 + 발표자 노트 |
| PPT (97–2003) | `PowerPoint Document` 레코드에서 슬라이드별 텍스트 추출 |
| EPUB | `container.xml` → OPF 스파인 → 챕터별 목차 이동, 내부 이미지 data URI 인라인 |
| MD | 제목·목록·체크박스·표·코드블록·인용·링크 렌더링, 목차 생성 |
| TXT/LOG/코드 | 줄번호 표시, UTF-8·EUC-KR(CP949) 자동 판별 |
| JSON/XML | 들여쓰기 포맷팅 후 코드 보기 |
| CSV/TSV | 따옴표 처리 파서 + UTF-8/CP949 자동 감지 + 표 렌더링 |
| 이미지 | JPEG·PNG·WebP·GIF·BMP·HEIC, EXIF 회전 보정, 핀치 줌 |
| ZIP | 내부 파일 트리 표시, 문서를 탭하면 **압축 해제 없이 메모리에서 바로 열기** (중첩 ZIP 포함) |

## 앱 특징

- **시스템 연동**: 카카오톡·메일·내 파일에서 “다른 앱으로 열기”/공유로 바로 열림 (`ACTION_VIEW`, `ACTION_SEND`, `*/*`)
- **최근 문서**: 최대 30개 기록, 개별/전체 삭제, 크기·형식·시각 표시
- **읽기 편의**: 글자 크기 조절(75–220%), 문서 내 검색(하이라이트·이전/다음), 목차 이동, Excel 시트 탭
- **개인정보**: `INTERNET` 권한을 요청하지 않습니다. 모든 파싱·렌더링은 기기 안에서 오프라인으로 수행됩니다.

## 빌드

```bash
# 로컬 (JDK 17 + Android SDK 35)
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease        # 서명 키를 주지 않으면 디버그 키로 서명되어 바로 설치 가능
```

릴리스 서명 키를 지정하려면:

```bash
export ALLDOC_KEYSTORE=/path/to/release.jks
export ALLDOC_KEYSTORE_PASSWORD=...
export ALLDOC_KEY_ALIAS=...
export ALLDOC_KEY_PASSWORD=...
./gradlew assembleRelease
```

### GitHub Actions

`.github/workflows/build-apk.yml`이 `main` 푸시 또는 수동 실행(`workflow_dispatch`)마다
debug/release APK를 빌드하고, 임시 키로 릴리스 서명한 뒤 아티팩트와 GitHub Release에 올립니다.

## 구조

```
app/src/main/java/com/pickle/alldocviewer/
├── MainActivity.kt              # VIEW/SEND 인텐트 수신
├── ViewerViewModel.kt           # 문서 로딩·최근 기록·뒤로가기 스택
├── core/                        # 순수 Kotlin 파서 (Android 의존 없음)
│   ├── DocumentEngine.kt        # 형식 판별 + 디스패치
│   ├── Zip.kt / Ole2.kt         # ZIP·OLE2 컨테이너 리더
│   ├── Pdf…(UI 레이어)          # PdfRenderer는 ui/PdfReader.kt
│   ├── HwpxParser.kt / HwpParser.kt
│   ├── DocxParser.kt / LegacyDocParser.kt
│   ├── XlsxParser.kt / LegacyXlsParser.kt
│   ├── PptxParser.kt / LegacyPptParser.kt
│   ├── EpubParser.kt
│   ├── Markdown.kt / TextFormats.kt / TextDecoder.kt
│   └── Dom.kt / Html.kt / Model.kt
├── data/                        # Uri 읽기, 최근 문서 저장
└── ui/                          # Compose 화면, WebView 리더, PDF/이미지/ZIP 뷰어
```

`core/`는 Android API를 쓰지 않으므로 JVM에서 바로 단위 테스트할 수 있습니다.

## CI 워크플로우 설치 (최초 1회)

GitHub App 토큰에는 `workflows` 권한이 없어 `.github/workflows/`에 파일을 직접 푸시할 수 없습니다.
저장소의 **`ci/build-apk.yml`** 내용을 GitHub 웹에서
`.github/workflows/build-apk.yml` 로 한 번만 만들어 주세요.
(저장소 → Add file → Create new file → 파일 이름에 `.github/workflows/build-apk.yml` 입력 → `ci/build-apk.yml` 내용 붙여넣기 → Commit)
커밋되는 순간 워크플로우가 실행되어 APK 아티팩트와 GitHub Release가 만들어집니다.

> 참고: CI가 매번 임시 키로 서명하므로, 새 빌드를 기존 앱 위에 설치할 때 서명이 다르면
> “앱이 설치되지 않음”이 나올 수 있습니다. 이때는 기존 앱을 삭제한 뒤 설치하세요.
> 검증 기록은 [`docs/verification.md`](docs/verification.md)에 있습니다.
