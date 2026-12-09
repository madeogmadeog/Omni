# Omni 만능 문서 뷰어 — 마스터 개발 문서

| 항목 | 내용 |
|---|---|
| 문서 버전 | v1.0 · 2026-12-09 |
| 문서 성격 | 제품 정의 + 기술 설계 + 출시 계획 (Claude Code 작업 지시서 겸용) |
| 저장소 | `github.com/madeogmadeog/Omni` (`main`) |
| 기준 커밋 | `de95976` — "검증 기록 문서 추가 및 서명 안내 보강" |
| 현재 자산 | 안드로이드 앱 **다봐 뷰어(AllDoc Viewer) v1.0.0** — `com.pickle.alldocviewer`, Kotlin/Compose, 순수 Kotlin 파서 18개(3,474줄) |
| 문서 위치 | `omni-doc-viewer/docs/DEVELOPMENT_SPEC.md` |
| 사용자 전달 사본 | `downloads/Omni_개발문서.md` (동일 내용) |

> **읽는 순서**: §0 → §1(제품 원칙) → §9(로드맵)만 읽어도 전체 그림이 잡힌다. Claude Code는 Phase를 시작할 때 해당 Phase 절과 §5·§6을 함께 읽고, 작업 목록을 위에서 아래로 실행한 뒤 "검증 기준"을 모두 통과해야 다음 Phase로 넘어간다.

---

## 0. 30초 요약 — 확정된 결정

| 항목 | 결정 | 근거 |
|---|---|---|
| 제품 | 문서를 **열어서 읽는 것 하나만** 하는 앱. 수정·편집·주석·변환 없음 | 사용자 요구(2026-12-09): "딱 한가지 기능인거야" |
| 데이터 | **완전 로컬 파싱**. 문서 바이트는 기기 밖으로 나가지 않음. 네트워크는 광고에만 사용 | 사용자 요구: "어떤 문서파일이든 읽을 수 있는 뷰어" + 오프라인 원칙 |
| 플랫폼 | Android(폰·폴더블·태블릿) + iOS(iPhone·iPad), 두 스토어 동시 출시 | 사용자 요구: "앱스토어랑 구글스토어 출시" |
| 스택 | **KMP 공유 코어(파서) + 네이티브 UI 2벌** — Android는 기존 Compose 앱 계승, iOS는 SwiftUI 신규 (§5.1) | 기존 Kotlin 파서 3,474줄을 100% 재사용, 텍스트 선택/줌은 네이티브 WebView·PDFKit이 가장 정확 |
| PDF | iOS = **PDFKit(PDFView)**, Android = **번들 pdf.js + WebView** (텍스트 레이어·선택·복사) (§2.3) | 현행 `PdfRenderer`는 래스터 전용이라 텍스트 복사 불가 |
| 나머지 포맷 | 공유 코어가 HTML로 변환 → WebView 렌더 (선택·복사·줌 네이티브) | 기존 구조 그대로, 두 플랫폼 동일 결과 |
| 광고 | Google AdMob **전면(Interstitial)** 1종, **문서 10회 열람마다 1회**, 영구 카운터, 실패해도 열람 차단 없음 (§7) | 사용자 요구 |
| 배포 | Play: `.aab` + Play App Signing / App Store: Xcode 26(iOS 26 SDK) + TestFlight | 2026년 스토어 필수 요건 |
| 일정 | Phase 1~4, 약 8~10주 (혼자 + Claude Code 기준) | §9 |

**미확인/가정 (진행 전 확인 필요)**

1. 스토어 개발자 계정: Google Play·Apple Developer 계정 보유 여부, **개인 계정인지 법인(주식회사 레코컬쳐) 계정인지** — 개인 계정이면 Play 비공개 테스트 12명/14일이 필수, 법인 계정은 D-U-N-S 번호가 필요하다(§8).
2. 앱 이름 "Omni"의 스토어 중복·상표 리스크(Omni Group의 생산성 앱군). 등록 전 스토어 검색으로 확인하고, 필요하면 "Omni 문서 뷰어"처럼 수식어를 붙인다.
3. AdMob 계정·결제 프로필(세금 정보) 등록 상태.
4. 최종 애플리케이션 ID(Android `applicationId`, iOS bundle id). **첫 업로드 후에는 변경 불가**이므로 Phase 1 시작 전에 확정한다.

---

## 1. 제품 정의

### 1.1 한 문장

> **어떤 환경, 어떤 해상도에서든, 모든 문서 파일을 열어 읽을 수 있는 뷰어. 그 이상은 하지 않는다.**

### 1.2 제품 핵심 원칙 (불변 — 기능 추가 시에도 깨면 안 됨)

| # | 원칙 | 구현 판정 기준 |
|---|---|---|
| P1 | **단일 기능**: 문서를 열고 읽는다. 수정·편집·주석·서명·변환·병합 기능 없음 | 편집 관련 UI·권한·의존성이 0개 |
| P2 | **완전 로컬 파싱**: 문서 바이트는 절대 외부로 전송하지 않는다 | 문서 로딩 경로에 네트워크 호출 0회(광고 SDK 제외). 비행기 모드에서 모든 포맷이 열림 |
| P3 | **모든 포맷**: PDF·한글·Office·전자책·텍스트/데이터/코드·이미지·ZIP을 앱 안에서 직접 해석 | 외부 앱 호출·뷰어 위임 없이 자체 렌더 |
| P4 | **모든 환경**: 폰·폴더블 접힘/펼침·태블릿·iPad, 회전, 분할 화면, 다크/라이트, 모든 글자 크기 | 기기 매트릭스(§10.3) 전 항목 통과 |
| P5 | **읽기의 기본기**: 모든 포맷에서 ① 롱프레스/드래그 텍스트 선택·복사 ② 두 손가락 핀치 줌·팬 ③ 더블탭 줌이 서로 충돌 없이 동작 | §4 제스처 표 전 항목 통과 |
| P6 | **열람 우선**: 광고·오류·권한 문제가 문서 열람을 막지 않는다 | 광고 실패/오프라인/ATT 거부 상태에서 열람 100% 성공 |

### 1.3 명시적 비목표 (요청이 와도 v1에서는 하지 않음)

- 문서 편집/저장, PDF 병합·분할·압축, 이미지→PDF 변환
- OCR(스캔 PDF 텍스트 인식), 필기·주석·형광펜
- 클라우드 동기화, 계정 로그인, 문서 공유 링크
- 서버 업로드·변환(온라인 변환 API 금지 — P2 위반)
- DRM(Adobe ADEPT, Fasoo DRM) 문서 복호화 — 열 수 없음을 정직하게 안내

### 1.4 대표 사용자 시나리오

| # | 상황 | 기대 동작 |
|---|---|---|
| S1 | 카카오톡으로 받은 `.hwp` 공고문을 탭 | "다른 앱으로 열기" 목록에 Omni → 바로 표시, 표/문단 유지, 텍스트 드래그 복사 |
| S2 | 메일 첨부 `.pdf` 200쪽 | 첫 페이지 1초 내 표시, 핀치 줌, 문장 드래그 복사, 페이지 점프 |
| S3 | 파일 앱에서 `.zip` 안의 `.docx` | 압축 해제 없이 목록 → 내부 문서 즉시 열기, 뒤로 가면 ZIP 목록 |
| S4 | Z Fold 접힌 상태로 읽다가 펼침 | 레이아웃 재배치, 읽던 위치·줌 유지(가능한 범위에서) |
| S5 | 비행기 모드 | 모든 포맷 정상 열람, 광고는 조용히 건너뜀 |
| S6 | 10번째 문서를 열었을 때 | 문서가 화면에 뜬 뒤 전면 광고 1회, 닫으면 읽던 화면 그대로 |

### 1.5 성공 지표 (출시 후 4주)

| 지표 | 목표 | 측정 |
|---|---|---|
| 크래시 없는 세션 비율 | ≥ 99.5% | Play Vitals / Xcode Organizer |
| ANR 비율 | < 0.3% | Play Vitals |
| 문서 열기 성공률(포맷별) | ≥ 98% (실패는 "지원 불가"로 분류된 것 제외) | 자체 이벤트(로컬 집계, 업로드 없음)* |
| 첫 화면 표시 시간 | 1MB docx ≤ 800ms, 20MB pdf 첫 페이지 ≤ 1.5s | 계측 로그 |
| 광고 노출/열람 비율 | 10회당 1회 ±5% | AdMob 콘솔 |

\* P2 원칙상 사용성 로그도 외부 전송하지 않는다. 지표는 스토어 콘솔·크래시 도구(선택) 수준에서 본다. 크래시 도구를 넣을 경우에도 **문서 내용·파일명은 절대 전송하지 않는다**(§5.12).

---

## 2. 지원 포맷 명세

### 2.1 포맷별 처리 경로

| 포맷 | 확장자 | 처리 엔진 (Android / iOS) | 렌더 방식 | 제약·폴백 |
|---|---|---|---|---|
| PDF | `.pdf` | **pdf.js(번들) / PDFKit** | 페이지 캔버스 + 텍스트 레이어 | 암호 PDF는 비밀번호 입력 후 열기, 실패 시 안내 |
| 한글 5.0 | `.hwp` | 공유 코어 `HwpParser` (OLE2 → zlib → HWP 레코드) | HTML | 본문 스트림 없으면 `PrvText` 미리보기 |
| 한글 | `.hwpx` | 공유 코어 `HwpxParser` (ZIP + XML) | HTML | 표·줄바꿈·탭 유지, 일부 개체는 안내 문구 |
| Word | `.docx` | `DocxParser` | HTML | 이미지 인라인(data URI), 각주는 본문 뒤 |
| Word 97–2003 | `.doc` | `LegacyDocParser` (OLE2 + 조각 테이블) | HTML | 필드 결과 유지, 매크로 문서는 본문만 |
| Excel | `.xlsx` | `XlsxParser` | HTML 표 + 시트 탭 | 10만 행 이상은 가상 스크롤(행 창) |
| Excel 97–2003 | `.xls` | `LegacyXlsParser` (BIFF8) | HTML 표 + 시트 탭 | 수식은 계산값, 없으면 수식 문자열 |
| PowerPoint | `.pptx` | `PptxParser` | 슬라이드 카드 + 노트 | 도형 내 텍스트 순서 보존 |
| PowerPoint 97–2003 | `.ppt` | `LegacyPptParser` | 슬라이드 카드 | 마스터 텍스트는 제외 |
| EPUB | `.epub` | `EpubParser` | 챕터 HTML + 목차 | DRM EPUB은 열 수 없음 안내 |
| Markdown | `.md` | `MarkdownParser` | HTML | 표·체크박스·코드블록 |
| 텍스트/로그 | `.txt` `.log` `.nfo` … | `TextDecoder` + `TextFormats` | 줄번호 HTML | 인코딩 자동 판별(§2.6) |
| 데이터 | `.csv` `.tsv` | `TextFormats.csv` | 표 | 구분자 자동 추정, 큰 파일 행 창 |
| 데이터 | `.json` `.xml` | `TextFormats.json/xml` | 들여쓰기 코드 | 10MB 초과 시 원문 보기 전환 |
| 웹 | `.html` `.htm` | `TextFormats.htmlSource` | **소스 코드로 표시** | 문서 내 스크립트 실행 금지(보안) |
| 코드 | `.kt` `.py` `.js` 등 40여 종 | `TextFormats.code` | 코드 보기 | 언어 라벨만 표시(구문 강조는 v1.1) |
| 이미지 | `.png` `.jpg` `.jpeg` `.webp` `.gif` `.bmp` `.heic` | 플랫폼 디코더 | 줌 가능한 이미지 | HEIC는 Android 8에서 미지원 → 안내 |
| 압축 | `.zip` | `ZipArchive` | 내부 트리 → 엔트리 즉시 열기 | 중첩 3단계, zip bomb 방어(§2.7) |

### 2.2 형식 판별 규칙 (확장자 → 시그니처 → 컨테이너 프로브)

현행 `core/DocumentEngine.kt`의 `detect()`가 이미 이 순서를 구현하고 있다. 공유 코어로 옮길 때 **동일 순서를 유지**한다.

1. **확장자** 소문자 매칭 (`.pdf`, `.hwp`, `.hwpx`, `.docx` …). `.xlsm`은 `.xlsx`로 취급.
2. 확장자가 없거나 신뢰할 수 없으면 **시그니처**:
   - `%PDF` → PDF / PNG·JPEG·GIF·BMP·RIFF-WEBP·ftyp(HEIC) → 이미지
   - `PK\x03\x04|05|07` → ZIP 계열 → 내부 프로브로 EPUB(`mimetype`=`application/epub+zip`), DOCX(`word/document.xml`), XLSX(`xl/workbook.xml`), PPTX(`ppt/presentation.xml`), HWPX(`Contents/content.hpf` 또는 `Contents/section*.xml`) 판별
   - `D0 CF 11 E0 A1 B1 1A E1` → OLE2 → 스트림 프로브: `FileHeader`(HWP), `WordDocument`(DOC), `Workbook`/`Book`(XLS), `PowerPoint Document`(PPT)
3. 그래도 모르면 **텍스트 추정**(제어문자 비율 < 2%, NUL 없음) → 코드/텍스트, 아니면 "지원하지 않는 형식" 안내.

**주의**: 확장자와 실제 내용이 다르면 내용을 신뢰한다(예: `.hwp`인데 실제 PDF). 사용자에게 "확장자와 실제 형식이 달라 PDF로 열었습니다" 같은 비차단 안내를 1회 표시.

### 2.3 PDF 상세 — **텍스트 선택·복사가 되는 엔진** (핵심 요구)

#### 문제

현재 Android 구현은 `android.graphics.pdf.PdfRenderer`로 **비트맵만** 그린다(`app/src/main/java/com/pickle/alldocviewer/ui/PdfReader.kt`). 이 방식은 텍스트 선택·복사·검색이 원천적으로 불가능하다. 사용자 요구 P5를 만족하려면 **텍스트 레이어가 있는 엔진**으로 교체해야 한다.

#### 엔진 비교

| 엔진 | 텍스트 선택/복사 | 렌더 품질 | 오프라인 | 라이선스 | 통합 난이도 | iOS | Android |
|---|---|---|---|---|---|---|---|
| **pdf.js** (Mozilla) | ✅ 텍스트 레이어(문자 단위) | 좋음(캔버스) | ✅ 에셋 번들 | Apache-2.0 | 중 (WebView 셸 직접 작성) | ✅ | ✅ **권장** |
| **PDFKit** (Apple) | ✅ 네이티브 선택·복사·검색 | 최상 | ✅ 내장 | OS 내장 | 하 | ✅ **권장** | ❌ |
| PDFium (Chromium) + 바인딩(`io.legere:pdfiumandroid` 등) | ✅ (텍스트 페이지 API로 직접 오버레이 구현 필요) | 최상 | ✅ | BSD-3 | 상 (선택 오버레이·핸들을 직접 구현) | △ (직접 빌드) | △ Phase 4 성능 업그레이드 후보 |
| PDFBox-Android | ✅ 추출 가능(문자열) | ❌ 복잡한 PDF 렌더 부정확 | ✅ | Apache-2.0 | 중 | ❌ | ❌ 뷰어용 아님(추출 전용) |
| Android `PdfRenderer` (현행) | ❌ **불가** | 좋음 | ✅ | OS 내장 | 하 | ❌ | ❌ 요구 미충족 |
| 상용 SDK(Nutrient/PSPDFKit, Syncfusion) | ✅ | 최상 | ✅ | 유료(연 수백만 원~) | 하 | ✅ | ✅ |

#### 결정

- **iOS: PDFKit `PDFView`** — 선택·복사·검색·핀치 줌·페이지 이동이 기본 제공. 구현량이 가장 적고 품질이 가장 좋다.
- **Android: pdf.js 번들 + 자체 셸 HTML** — 텍스트 레이어를 직접 그려 선택·복사가 되고, iOS와 동일한 UX를 흉내 낼 수 있으며, 네이티브 라이브러리(16KB 페이지 정렬 등) 부담이 없다. Phase 4에서 대용량 성능이 문제가 되면 PDFium으로 교체할 수 있도록 `PdfRendererAdapter` 인터페이스로 격리한다.

#### pdf.js 셸 사양 (Android)

- 에셋: `assets/pdfjs/pdf.min.mjs`, `assets/pdfjs/pdf.worker.min.mjs`, `assets/pdfjs/viewer.html`, `viewer.css`, `viewer.js` (pdfjs-dist build 커밋 고정, 버전 명시).
- 문서 바이트 전달: `WebViewAssetLoader`의 커스텀 `PathHandler`로 `https://appassets.androidplatform.net/__doc/<sessionId>.pdf` 요청에 `WebResourceResponse("application/pdf", null, ByteArrayInputStream(bytes))` 응답. **base64 문자열로 넘기지 않는다**(대용량에서 메모리 1.33배 증가).
  - `shouldInterceptRequest` 화이트리스트: `appassets.androidplatform.net/__doc/*`, `appassets.androidplatform.net/pdfjs/*`, `data:`, `about:blank`. 그 외 URL은 **403 응답**(네트워크 차단을 코드로 보장).
- 페이지 전략: 세로 연속 스크롤, **가상 페이지 윈도우**(현재 ±2페이지만 캔버스 유지), 캔버스 최대 변 4096px, `devicePixelRatio` 반영.
- 텍스트 레이어: pdf.js `TextLayer` API로 페이지마다 `<div class="textLayer">` 생성, `--scale-factor` CSS 변수 동기화. `user-select: text; -webkit-user-select: text;` 이므로 롱프레스 선택·드래그·복사가 네이티브로 동작.
- 줌: 컨테이너에 `touch-action: pan-y`, 포인터 이벤트로 2손가락 거리 비율 계산 → 제스처 중에는 `transform: scale()`(부드러움) → 손을 떼면 150ms 디바운스 후 해당 스케일로 **재렌더**(선명도) 후 transform 초기화. 범위 0.75×~5.0×.
- 더블탭: 1× ↔ 2× 토글, 탭 지점을 기준으로 스크롤 보정.
- 검색: 페이지별 `getTextContent()` 캐시 → 문자열 매칭 → 사각형 하이라이트, 이전/다음 이동.
- 암호 PDF: `onPassword` 콜백 → 네이티브 입력 다이얼로그(`@JavascriptInterface`) → `updatePassword`.
- 실패 시: `PdfRenderer`(현행) 폴백으로 최소 열람 보장(텍스트 복사 불가 안내 문구 1회).

#### PDFKit 사양 (iOS)

- `PDFView`: `autoScales = true`, `displayMode = .singlePageContinuous`, `displayDirection = .vertical`, `usePageViewController(false)`, `backgroundColor` 시스템 배경.
- 선택: 기본 활성(`PDFView`는 텍스트 선택 기본 제공). "전체 복사"는 `PDFDocument.string`으로 처리.
- 줌: `minScaleFactor = 0.5`, `maxScaleFactor = 6`. 더블탭은 `UITapGestureRecognizer(numberOfTapsRequired: 2)`로 1×↔2× (`scaleFactor` 조정, `go(to:)`로 중심점 유지).
- 야간 모드: `PDFView`는 자동 반전이 없으므로 iOS 13+ `overrideUserInterfaceStyle` + `pageBackgroundColor` 조정. 스캔 문서는 "야간 반전" 토글(이미지 반전) 제공.
- 암호: `PDFDocument` `isLocked` 확인 → `unlock(withPassword:)`.

#### 대용량·특이 PDF 규칙

| 상황 | 규칙 |
|---|---|
| 500쪽 이상 | 페이지 윈도우 + 썸네일 없음, 목차(아웃라인) 우선 표시 |
| 100MB 초과 | 열기 전 "큰 문서입니다. 표시까지 시간이 걸릴 수 있습니다" 안내(차단 아님) |
| 손상 PDF | 부분 복구 시도(페이지 단위 실패 허용), 실패 페이지만 안내 |
| 벡터 폰트 미포함 | pdf.js는 대체 폰트로 렌더(깨짐 허용), PDFKit은 시스템 폰트 대체 |
| 서명/양식(PDF AcroForm) | 표시만. 입력·서명 금지(P1) |

### 2.4 한글 문서 (HWP 5.0 / HWPX)

| 항목 | HWP 5.0 | HWPX |
|---|---|---|
| 컨테이너 | OLE2(CFB) | ZIP |
| 본문 위치 | `BodyText/Section0..N` | `Contents/section0.xml` |
| 압축 | `FileHeader` 속성 bit0 = zlib 압축 | ZIP deflate |
| 레코드 | tag 66(PARA_HEADER)·67(PARA_TEXT)·72(TABLE) | XML 문단/표 |
| 구현 | `core/HwpParser.kt` + `core/Ole2.kt` | `core/HwpxParser.kt` + `core/Dom.kt` |
| 3.x 이하 | ❌ 미지원(안내 문구) | — |

보완 필요(v1.1): 표 셀 병합(colspan/rowspan), 각주, 머리말/꼬리말, 이미지(`BinData/*` → data URI), 글자 모양(굵게/기울임) 일부. 현재는 텍스트·표 구조 중심.

### 2.5 MS Office

- **DOCX/XLSX/PPTX**: OOXML = ZIP + XML. 공유 코어가 XML을 파싱해 HTML 표/문단으로 변환. 관계(relationship)·스타일은 최소 해석.
- **DOC/XLS/PPT(97–2003)**: OLE2 + 바이너리 레코드. `LegacyDocParser`(조각 테이블), `LegacyXlsParser`(BIFF8 SST/LABELSST/RK/MULRK/FORMULA), `LegacyPptParser`(슬라이드 텍스트).
- 공통 규칙: 이미지 인라인은 **총 8MB까지만** data URI로 삽입, 초과분은 "[이미지 생략]"으로 대체(메모리 보호). 차트·SmartArt·수식은 텍스트 대체 또는 생략 안내.

### 2.6 텍스트 인코딩 판별 정책

현행 `core/TextDecoder.kt` 순서를 표준으로 삼는다.

1. BOM: UTF-8(BOM) → UTF-16 LE/BE
2. BOM 없는 UTF-16 추정(한쪽 바이트 0 비율)
3. **엄격 UTF-8 검증**(invalid byte 발생 시 실패)
4. EUC-KR / CP949(=`x-windows-949`, `MS949`)
5. Latin-1 폴백

추가 규칙: ① 판별 결과를 문서 상단 안내에 1회 표시(`문자 인코딩: CP949`) ② "인코딩 다시 선택" 메뉴(UTF-8 / CP949 / UTF-16 / 자동) ③ CSV 구분자 추정은 `, ; \t |` 빈도 기반, 실패 시 `,`.
KMP 이식 시 CP949 디코더가 문제가 된다(§6.2): Android는 `Charset.forName("x-windows-949")`, iOS는 `CFStringConvertEncodingToNSStringEncoding(kCFStringEncodingEUC_KR)`로 처리하는 `expect/actual`을 둔다.

### 2.7 ZIP · 중첩 · 안전 한도

| 규칙 | 값 | 이유 |
|---|---|---|
| 엔트리 수 상한 | 20,000 | 트리 폭주 방지 |
| 단일 엔트리 해제 상한 | 96MB (`ByteSource.MAX_ENTRY_BYTES`) | OOM 방지 |
| 전체 해제 상한 | 256MB | 동시성 포함 |
| 중첩 ZIP 깊이 | 3 | 무한 중첩 방지 |
| 압축비 폭탄 | 해제/압축 비율 > 200:1 이고 해제 > 32MB → 중단 | zip bomb |
| 암호 ZIP | 열람 불가 안내, 목록만 표시 | 복호화 미지원 |
| 파일명 인코딩 | ZIP UTF-8 플래그 없으면 CP949 시도 | 한국 ZIP 다수 |

### 2.8 지원 제외 & 사용자 안내 문구

| 입력 | 표시 문구(초안) |
|---|---|
| DRM EPUB | "이 전자책은 DRM으로 보호되어 있어 열 수 없습니다." |
| HWP 3.x | "한글 3.x 이하 문서는 지원하지 않습니다. 한글에서 저장 후 다시 시도해 주세요." |
| 암호 ZIP | "암호가 걸린 압축 파일은 열 수 없습니다. 압축을 푼 뒤 문서를 열어 주세요." |
| 알 수 없는 바이너리 | "지원하지 않는 파일 형식입니다. (형식: 알 수 없음 · 12.4MB)" |
| 손상 파일 | "파일이 손상되었거나 일부만 전송된 것 같습니다. (원인: ZIP 헤더 오류)" |

---

## 3. 모든 환경·모든 해상도 대응

### 3.1 지원 기기 매트릭스

| 플랫폼 | 최소 | 대상 | 필수 확인 기기 |
|---|---|---|---|
| Android | 8.0 (API 26) | 16 (API 36) | Galaxy Z Fold8(접힘 6.5" / 펼침 8"), Pixel 9, Galaxy Tab S10, 8" 태블릿 1종 |
| iOS | 16.0 | 26 | iPhone 17 Pro, iPhone SE(4.7"), iPad Pro 13", iPad mini 8.3" |

### 3.2 브레이크포인트와 레이아웃 규칙

| 폭 | 이름 | 홈 | 리더 |
|---|---|---|---|
| < 600dp | compact | 1열 목록, FAB "문서 열기" | 본문 1열, 상하 여백 16dp, 본문 최대 폭 제한 없음 |
| 600–839dp | medium | 2열 그리드 | 본문 최대 폭 720dp 중앙 정렬, 좌측 목차 패널(접기 가능) |
| ≥ 840dp | expanded | 3열 + 최근 문서 카드 | **좌: 목차/시트 탭, 우: 본문(최대 900dp)**, 페이지 점프 상시 노출 |

- HTML 템플릿의 `main{max-width:900px}` 규칙을 유지한다.
- 회전: 리더 화면은 **읽던 스크롤 위치·줌·페이지를 보존**한다(Android: `rememberSaveable` + WebView `saveState()`, iOS: `PDFView.scaleFactor`·`currentDestination` 저장/복원).
- 멀티윈도우/분할: 폭이 바뀌어도 레이아웃만 재배치, 문서 재파싱 금지.
- Android 16(API 36)은 **600dp 이상 화면에서 화면 방향 고정을 무시**한다 → 방향 고정 사용 금지, 모든 화면이 양방향 대응.
- Edge-to-edge 필수(targetSdk 35+): 시스템 바 인셋을 Compose `WindowInsets`로 처리하고, 리더 상단 툴바는 상태바 인셋, 하단 툴바는 내비게이션 바 인셋을 반영.

### 3.3 폴더블(Z Fold) 전환

- 접힘↔펼침 시 `Configuration` 변경 → **ViewModel은 유지되고 WebView는 재생성될 수 있음**. 따라서:
  - 문서 파싱 결과(`HtmlDoc`)는 ViewModel/코어에 보관(재파싱 금지),
  - WebView 재생성 시 `scrollY`·글자 크기·줌을 복원(`js: omniRestore({y, zoom})`),
  - PDF는 페이지 인덱스·스케일 복원.
- 접힌 상태에서 표가 넘치면 표 컨테이너만 가로 스크롤, 본문은 줄바꿈.

### 3.4 테마·글자 크기

| 항목 | Android | iOS |
|---|---|---|
| 테마 | Material 3 dynamic color + 시스템 다크 | 시맨틱 컬러 + `overrideUserInterfaceStyle` |
| 글자 크기 | 앱 내 슬라이더 75–220% (`--base` px) + 시스템 글꼴 배율 | 앱 슬라이더 + Dynamic Type(본문 HTML은 `-apple-system` + `font-size:var(--base)`) |
| 문서 다크 | HTML `body.dark` 클래스 / PDF 야간 반전 토글 | 동일 규격 공유 |
| 대비 | WCAG AA(4.5:1) 이상 | 동일 |

### 3.5 시스템 연동

**Android (현행 유지 + 보완)**

- `ACTION_VIEW`(`content://`, `file://`, `*/*` + 20여 MIME), `ACTION_SEND`, `ACTION_SEND_MULTIPLE` — 현행 `AndroidManifest.xml` 그대로.
- 보완: `android:enableOnBackInvokedCallback="true"`(예측 뒤로가기), `content://` URI 권한 유지(`takePersistableUriPermission` — 최근 문서 재열기), 공유 인텐트로 여러 파일이 오면 목록 시트.
- "다른 앱으로 열기" 목록 노출 순위: HWP/PDF MIME 명시 필터가 있어 카카오톡·메일에서 상위 노출된다.

**iOS (신규)**

| 기능 | 구현 |
|---|---|
| 파일 앱에서 열기 | `CFBundleDocumentTypes` + `UTImportedTypeDeclarations`(hwp/hwpx/pdf/docx/xlsx/pptx/epub/zip/md/txt 등), `LSHandlerRank = Alternate` |
| "열기" 시 원본 위치 접근 | `LSSupportsOpeningDocumentsInPlace = YES`, `UIFileSharingEnabled = YES` |
| 다른 앱의 공유 시트에 노출 | **Share Extension** 타깃(Phase 2 후반). 문서 타입만 받고, 공유된 파일을 App Group 컨테이너에 복사 후 앱 딥링크 |
| 앱으로 파일 드래그(아이패드) | `.onDrop` + `UTType` 허용 |
| 최근 문서 재열기 | `UIDocumentPicker`로 받은 URL은 **security-scoped bookmark**로 저장 |

---

## 4. 텍스트 선택·복사 + 핀치 줌 (전 포맷 공통 UX)

### 4.1 제스처 표준 (모든 뷰어 동일)

| 제스처 | 동작 | 비고 |
|---|---|---|
| 한 손가락 탭 | 툴바 표시/숨김 | 선택 중에는 선택 해제가 우선 |
| 롱프레스 | **단어 선택** + 핸들 표시 | 0.4s, 햅틱 |
| 핸들 드래그 | 선택 범위 확장 | 네이티브 |
| 두 손가락 핀치 | 줌(0.75×–5×) | 선택 중에도 동작, 선택 유지 |
| 두 손가락 드래그(줌 상태) | 팬 | 줌 1×에서는 세로 스크롤이 우선 |
| 더블탭 | 1× ↔ 2× (탭 지점 기준) | 선택 영역이 있으면 무시 |
| 한 손가락 드래그(본문) | 세로 스크롤 | |
| 가로 스와이프(표·코드) | 해당 컨테이너만 가로 스크롤 | 페이지 넘김 없음(연속 스크롤 방식) |
| 스와이프(이미지 뷰어) | 다음/이전 이미지 | 이미지 세트일 때만 |

### 4.2 구현 원칙 — "선택과 줌은 플랫폼 네이티브에 맡긴다"

1. **텍스트 계열(PDF 제외 전부)**: 파서가 만든 HTML을 WebView에 표시하고, 선택·복사는 **WebView의 네이티브 선택**을 그대로 쓴다. 자체 선택 오버레이를 만들지 않는다(핸들·돋보기·접근성 품질 확보).
2. **줌**: Android WebView는 `settings.setSupportZoom(true)`, `builtInZoomControls = true`, `displayZoomControls = false`, viewport `user-scalable=yes, maximum-scale=5`. iOS WKWebView는 viewport만 허용하면 스크롤뷰 핀치가 기본 동작. **CSS `transform`으로 직접 페이지를 확대하지 않는다**(선택 좌표·접근성 트리 어긋남).
3. **더블탭 줌**: 플랫폼 기본에 없으므로 JS로 구현하되, `touch-action: manipulation`으로 브라우저 기본 더블탭 줌을 끄고 우리 핸들러만 동작시킨다. 선택 영역이 비어 있지 않으면 무시.
4. **PDF**: iOS는 `PDFView` 네이티브 선택. Android는 pdf.js 텍스트 레이어(문자 단위 `<span>`)가 같은 역할. 줌은 §2.3 사양.
5. **이미지**: 현행 `ZoomableImage`(Compose) 유지. iOS는 `UIScrollView` 기반 `ZoomableImageView`.

### 4.3 선택·줌 충돌 해소 규칙

| 상황 | 규칙 |
|---|---|
| 선택 중 핀치 시작 | 선택 유지, 줌만 적용. 손 뗀 뒤에도 선택 핸들 유지 |
| 선택 중 더블탭 | 무시(선택 해제 안 함) |
| 표 위에서 가로 드래그 | 표 가로 스크롤. 텍스트 선택은 롱프레스 후 드래그로만 |
| 코드 블록 가로 스크롤 | `pre`만 `overflow-x:auto`, 본문 선택은 롱프레스 |
| 줌 1× 초과 상태에서 세로 드래그 | 팬(문서 이동) |
| 선택 후 스크롤 | 스크롤하면 선택 유지, 툴바의 "복사"로 복사 |
| 페이지 점프/목차 이동 | 선택 자동 해제 |
| 줌 상태에서 회전 | 줌 유지, 폭만 재계산 |

### 4.4 복사 UX

- 선택 시 뜨는 네이티브 메뉴에 **복사**가 포함되면 추가 UI 없음. 보조로 리더 상단 ⋮ 메뉴에:
  - **"이 페이지 텍스트 복사"** (PDF: 현재 페이지, HTML: 현재 보이는 구간 대략)
  - **"문서 전체 텍스트 복사"** — 코어의 `plainText` 사용(파서가 이미 생성). 클립보드 용량 보호를 위해 2MB 초과 시 확인 다이얼로그.
  - **"검색"** — 문서 내 검색, 하이라이트, 이전/다음.
- 복사 결과 알림: Android `Toast`/Snackbar, iOS 햅틱 + 상단 배너("복사됨").

### 4.5 HTML 렌더 계약 (선택·줌이 깨지지 않는 CSS 규칙)

- `html { -webkit-text-size-adjust: 100%; }` — 시스템 글자 배율로 인한 이중 확대 방지.
- 본문 `user-select: text`; 줄번호(`.line::before`)만 `user-select: none`.
- `overflow-wrap: anywhere`로 긴 URL·영문이 화면을 넘지 않게.
- 표는 `.table-wrap{overflow-x:auto}` 안에만 넣는다.
- 이미지 `max-width:100%; height:auto`.
- 링크는 `target` 무시, 외부 이동 차단(오프라인 원칙) — 탭하면 "링크는 열 수 없습니다" 토스트. v1.1에서 시스템 브라우저 열기 옵션 검토.
- `@media (prefers-color-scheme: dark)` 대신 **명시적 클래스**(`body.dark`)로 제어(앱 설정과 시스템이 다를 수 있음).
- `<meta name="viewport" content="width=device-width, initial-scale=1, user-scalable=yes, maximum-scale=5, viewport-fit=cover">`

---

## 5. 아키텍처

### 5.1 기술 스택 결정

| 기준(가중치) | A. Flutter 단일 코드 | **B. KMP 코어 + 네이티브 UI 2벌 (권장)** | C. Compose Multiplatform |
|---|---|---|---|
| 기존 파서 재사용 (25%) | 낮음 — Dart로 전면 포팅(3,474줄, 바이너리 파서) | **높음 — Kotlin 그대로, 어댑터만 교체** | 높음 |
| 텍스트 선택·줌 품질 (20%) | 좋음(WebView 플러그인) | **최상(네이티브 WebView/PDFKit)** | 중상(서드파티 WebView 래퍼 의존) |
| PDF 엔진 선택 자유도 (15%) | 중(pdfx/Syncfusion) | **높음(PDFKit + pdf.js)** | 중 |
| 광고·스토어 연동 리스크 (15%) | 낮음 | **낮음(공식 SDK 직접)** | 중(AdMob iOS 브리지 필요) |
| 초기 개발 속도 (10%) | 중(Dart 포팅 + 검증) | 중(코어 이식 + iOS UI 신규) | 중상 |
| iOS 안정성·심사 리스크 (10%) | 낮음 | **낮음(순수 SwiftUI)** | 중(Compose 런타임 포함) |
| 유지보수 (5%) | 높음(1벌) | 중(2벌, 얇음) | 높음 |
| **가중 합계** | 6.4 | **8.7** | 7.1 |

**결정: B안.** 이유 요약:
1. 이 앱의 가치는 **파서**에 있고, 파서는 이미 Kotlin으로 검증됐다(§10.1 검증 기록). Dart 재작성은 가장 큰 리스크를 새로 만든다.
2. 요구사항의 절반(선택·복사·줌·시스템 연동·광고)은 **플랫폼 네이티브가 정답**이다. 네이티브 UI면 이 부분이 "설정 몇 줄"이 된다.
3. Android 앱은 이미 동작하는 UI(2,005줄)가 있으므로, 실제 신규 작업은 iOS UI 한 벌 + 코어 이식이다.

**대안 전환 조건**: iOS UI를 혼자 감당하기 어렵거나 화면이 10개를 넘어가면 C안(Compose Multiplatform)으로 전환한다. 코어 이식 결과물은 A/B/C 모두에서 그대로 쓰이므로 **Phase 1의 코어 작업은 어떤 선택에서도 손해가 없다**.

### 5.2 저장소 구조 (목표)

```
omni-doc-viewer/
├── settings.gradle.kts          # include(":shared", ":androidApp")
├── shared/                      # KMP — Android/iOS 공용 (문서 해석·모델·광고 정책)
│   ├── build.gradle.kts         # androidTarget(), iosArm64(), iosSimulatorArm64()
│   └── src/
│       ├── commonMain/kotlin/com/omni/core/      # 파서 18종(이식)
│       ├── commonMain/kotlin/com/omni/model/     # Document, HtmlDoc, Toc, LoadedDocument
│       ├── commonMain/kotlin/com/omni/render/    # HtmlTemplate(문자열 생성), Zoom/Selection JS 계약
│       ├── androidMain/kotlin/com/omni/platform/ # Inflater, Charset, Base64
│       ├── iosMain/kotlin/com/omni/platform/     # zlib cinterop, EUC-KR(iconv/Foundation), Base64
│       └── commonTest/kotlin/                    # 골든 테스트 + 픽스처
├── androidApp/                  # 기존 app/ 이동 (Compose UI, WebView, pdf.js assets, AdMob)
├── iosApp/                      # Xcode 프로젝트 (SwiftUI, PDFKit, WKWebView, AdMob)
├── docs/DEVELOPMENT_SPEC.md
├── ci/build-apk.yml             # (건드리지 않음, 별도 승인 후 확장)
└── README.md
```

> **주의(사용자 지시)**: `ci/`와 기존 앱 코드는 이번 작업에서 수정하지 않는다. 문서만 추가한다. 구조 개편은 Phase 1에서 별도 커밋으로 진행한다.

### 5.3 계층

| 계층 | 책임 | 금지 사항 |
|---|---|---|
| `core` (공유) | 바이트 → 형식 판별 → HTML/PDF/이미지/압축 모델 | Android/iOS API, 파일 I/O, 스레드, UI |
| `platform` (기대/실제) | inflate, charset, base64, 시간 | 파싱 로직 |
| `render` (공유) | HTML 템플릿·CSS·JS 생성(문자열) | WebView 직접 접근 |
| UI (각 플랫폼) | 파일 선택, WebView/PDFView 호스팅, 광고, 최근 문서, 설정 | 문서 바이트 해석 |
| `ads` (각 플랫폼 + 공유 정책) | 카운터 규칙(공유), SDK 호출(플랫폼) | 광고가 로딩을 블록 |

### 5.4 데이터 모델

```kotlin
// shared/commonMain — 공용 모델 (Swift에는 ObjC 친화 파사드로 노출)
data class DocumentRef(
    val uri: String,              // content://, file://, 또는 iOS bookmark id
    val displayName: String,
    val sizeBytes: Long?,
    val mimeType: String?,
    val lastOpenedAt: Long? = null
)

data class TocEntry(val title: String, val anchor: String, val level: Int = 1)

data class HtmlDoc(
    val title: String,
    val bodyHtml: String,         // 완전 이스케이프된 조각
    val toc: List<TocEntry> = emptyList(),
    val formatLabel: String = "",
    val plainText: String = "",   // "전체 복사"·검색용
    val tabs: List<TocEntry> = emptyList(),
    val notices: List<String> = emptyList()
)

sealed interface LoadedDocument {
    data class Html(val doc: HtmlDoc) : LoadedDocument
    data class Pdf(val name: String, val bytes: ByteArray, val pageCountHint: Int = 0) : LoadedDocument
    data class Image(val name: String, val bytes: ByteArray) : LoadedDocument
    data class Archive(val name: String, val entries: List<ArchiveEntry>) : LoadedDocument
    data class Unsupported(val name: String, val reason: String) : LoadedDocument
}

data class ArchiveEntry(val path: String, val sizeBytes: Long, val isDirectory: Boolean)
```

**상태 모델**

```kotlin
sealed interface ViewerState {
    data object Idle : ViewerState
    data class Loading(val ref: DocumentRef, val startedAt: Long) : ViewerState
    data class Ready(val ref: DocumentRef, val document: LoadedDocument, val sessionId: String) : ViewerState
    data class Failed(val ref: DocumentRef, val reason: FailureReason, val message: String) : ViewerState
}

enum class FailureReason { UNSUPPORTED, CORRUPT, TOO_LARGE, PERMISSION, DRM, UNKNOWN }
```

- **sessionId**: 문서 열기 1회당 1개(광고 카운터 중복 방지 키). 화면 회전·재구성으로 바뀌면 안 된다.
- 최근 문서: 최대 30개, `(uri, displayName, size, openedAt)`. iOS는 security-scoped bookmark를 별도 보관.
- 설정: 글자 크기, 테마, PDF 야간 반전, (iOS) 광고 추적 동의 상태 캐시.

### 5.5 로딩 파이프라인

```
[플랫폼] URI/URL 수신
  → 권한 확인(content:// read, iOS startAccessingSecurityScopedResource)
  → 크기 확인(> 512MB 차단·안내)
  → 바이트 로드(스트리밍, 최대 96MB 기본)
  → [공유] DocumentEngine.detect(name, bytes)
  → [공유] parse → LoadedDocument
  → [플랫폼] 렌더(WebView / PDFView / ImageView / ArchiveList)
  → 첫 콘텐츠 프레임 → AdGate.onDocumentReady(sessionId)
```

- 파싱은 **백그라운드**(Android `Dispatchers.Default`, iOS `Task.detached(priority: .userInitiated)`), 취소 가능해야 한다(뒤로가기 시 `cancel()`).
- 로딩 중에도 이전 문서를 즉시 닫지 않는다(빈 화면 깜빡임 방지) — 새 문서 준비 완료 시 교체.

### 5.6 상태 관리

| 플랫폼 | 방식 |
|---|---|
| Android | `ViewerViewModel`(StateFlow) — 현행 유지·확장. `SavedStateHandle`에 ref·페이지·스크롤 저장 |
| iOS | `@Observable final class ViewerModel` + `@MainActor`. 상태 전이는 동일 규칙 |
| 공유 | 상태 전이 규칙은 문서(§5.5)로 고정하고, 플랫폼별 구현은 얇게 |

### 5.7 렌더 계약 — HTML (보안 포함)

- 파서는 **모든 텍스트를 이스케이프**하고 태그를 직접 생성한다. 사용자 문서의 HTML은 절대 그대로 삽입하지 않는다(`.html` 파일도 소스로 표시).
- 템플릿은 CSP를 포함한다:
  ```html
  <meta http-equiv="Content-Security-Policy"
        content="default-src 'none'; img-src data:; style-src 'unsafe-inline'; script-src 'unsafe-inline'">
  ```
- Android WebView: `javaScriptEnabled=true`(우리 스크립트용), `domStorageEnabled=false`, `allowFileAccess=false`, `allowContentAccess=false`, `blockNetworkLoads=true`, `shouldInterceptRequest` 화이트리스트.
- iOS WKWebView: `loadHTMLString(_, baseURL: nil)`, `WKNavigationDelegate.decidePolicyFor`에서 `http/https` **취소**, `WKUIDelegate` 없음(JS alert 차단), `configuration.websiteDataStore = .nonPersistent()`.
- JS 브리지(최소): `omniSetScale(px)`, `omniRestore({y, zoom})`, `omniSelectAll()`, `omniCopyAll()`, `omniFind(term)`, `omniJump(anchor)` — Android `@JavascriptInterface`, iOS `WKScriptMessageHandler`.

### 5.8 성능 목표

| 항목 | 목표 |
|---|---|
| 앱 콜드 스타트 → 홈 표시 | ≤ 1.2s (중급기) |
| 1MB docx 첫 렌더 | ≤ 800ms |
| 20MB PDF 첫 페이지 | ≤ 1.5s, 페이지 전환 ≤ 250ms |
| 1,000쪽 PDF 메모리 | ≤ 350MB (페이지 윈도우 + 캔버스 회수) |
| 스크롤 | 60fps 유지(긴 표·로그 가상화) |
| 문서 전환 | 이전 문서 메모리 즉시 회수(WebView `destroy()`, PDF `close()`) |

### 5.9 메모리·OOM 전략

1. **바이트 상한**: 파일 96MB(기본) — 초과 시 "큰 문서" 확인 후 스트리밍 모드(텍스트 계열만).
2. **이미지**: 디코딩 전 `inSampleSize`/`CGImageSource` 썸네일로 화면 크기 기준 다운샘플, 최대 4096px.
3. **HTML 이미지**: 총 8MB 상한, 초과분 생략 표시.
4. **PDF 캔버스**: 화면 밖 페이지 즉시 `recycle`/`width=0` 처리, 최대 3페이지 유지.
5. **로그/CSV**: 5만 줄 초과 시 **행 창(윈도) 렌더**(1,000줄 단위, 위아래 여백 스페이서).
6. **OOM 대비**: `largeHeap=true` 유지(Android), iOS는 `autoreleasepool` + `ByteArray` 복사 최소화. `OutOfMemoryError`/`didReceiveMemoryWarning` 시 문서를 닫고 "메모리가 부족해 문서를 닫았습니다" 안내(크래시 금지).

### 5.10 프라이버시 설계

| 항목 | 처리 |
|---|---|
| 문서 데이터 | 기기 내 처리, 전송 없음 |
| 네트워크 | 광고 SDK만 사용. 문서 URL·파일명·내용은 SDK에 전달 금지(`setContentUrl` 사용 금지) |
| 최근 문서 | 로컬 저장(파일명 포함 가능), 앱 삭제 시 함께 삭제 |
| 광고 식별자 | Android `AD_ID`, iOS ATT 동의 시 IDFA. 거부 시 비맞춤 광고 |
| 크래시 로그(선택) | 문서명·경로·내용 마스킹, `collectionEnabled` 기본 off 또는 스크럽 |
| 스토어 신고 | Play 데이터 보안·Apple 개인정보 라벨에 "광고용 기기 ID 수집" 명시 |

### 5.11 에러 모델 & 엣지 케이스

**에러 모델** — 모든 실패는 `FailureReason` + 사용자 문구 + 복구 동작으로 표현한다. 크래시로 끝나는 경로는 없다.

| 이유 | 발생 예 | 사용자 문구 | 복구 동작 |
|---|---|---|---|
| `UNSUPPORTED` | 알 수 없는 바이너리, HWP 3.x | "지원하지 않는 파일 형식입니다" | 닫기 / 다른 파일 열기 |
| `CORRUPT` | ZIP·OLE 헤더 손상, 잘린 PDF | "파일이 손상되었습니다" | 부분 열기 시도(PDF·XLSX), 실패 시 닫기 |
| `TOO_LARGE` | 512MB 초과 | "파일이 너무 큽니다" | 닫기(텍스트 계열은 스트리밍 모드 제안) |
| `PERMISSION` | URI 권한 만료, iOS 보안 스코프 해제 | "파일에 접근할 수 없습니다. 다시 선택해 주세요" | 파일 재선택 |
| `DRM` | DRM EPUB | "DRM으로 보호된 문서입니다" | 닫기 |
| `OUT_OF_MEMORY` | 대용량 이미지/PDF | "메모리가 부족해 문서를 닫았습니다" | 앱은 살아 있고 홈으로 복귀 |
| `UNKNOWN` | 그 외 | "문서를 열 수 없습니다 (코드: E-###)" | 재시도 |

**엣지 케이스 표**

| 상황 | 처리 |
|---|---|
| 확장자와 실제 형식 불일치 | 실제 형식으로 열고 안내 1회 |
| 0바이트 파일 | "빈 파일입니다" (오류 아님) |
| 파일명에 이모지·NFC/NFD 혼용 | 정규화 후 표시, 중복 이름은 경로로 구분 |
| 같은 문서를 여러 번 열기 | 매번 새 sessionId, 카운트 1회 |
| ZIP 안의 암호 ZIP | 목록에 표시, 열기 시 안내 |
| ZIP 경로 조작(`../../`) | 엔트리명 정규화, 상위 경로 무시 |
| 중첩 ZIP 4단계 | "더 이상 중첩된 압축은 열 수 없습니다" |
| XLSX 시트 100개 | 시트 탭 가로 스크롤, 지연 렌더 |
| CSV 5만 줄 초과 | 행 창 렌더(1,000줄 단위) |
| 로그 100MB | 앞 5만 줄 + "나머지는 잘렸습니다"(또는 검색 모드) |
| PDF 암호 오입력 3회 | 입력 다이얼로그 유지, 닫기 가능 |
| 회전·폴더블 전환 중 로딩 | 로딩 취소 후 재시작하지 않고, 완료된 파싱 결과 재사용 |
| 앱 백그라운드 → 복귀 | 상태 그대로, 광고는 복귀 시 표시하지 않음 |
| 공유 인텐트로 10개 파일 | 첫 파일만 열고 나머지는 최근 목록에 추가(안내) |
| 외부 저장소 권한 거부(Android 8) | SAF 파일 선택기만 사용, 앱은 정상 동작 |
| 클립보드 매우 큰 텍스트(2MB+) | 확인 다이얼로그 후 복사 |
| iOS 보안 스코프 만료 | "다시 선택" 배너 + 파일 선택기 |

---

## 6. 기존 자산 재사용·이식 계획

### 6.1 코어 파일 목록 (기준: 커밋 `de95976`, 경로 `omni-doc-viewer/app/src/main/java/com/pickle/alldocviewer/core/`)

| 파일 | 줄 | 역할 | iOS 이식 난이도 |
|---|---:|---|---|
| `DocumentEngine.kt` | 227 | 형식 판별·디스패치·ZIP 아웃라인 | 낮음 |
| `Model.kt` | 61 | `HtmlDoc`, `DocFormat`, 예외 | 낮음 |
| `Zip.kt` | 163 | `ByteSource`(96MB 상한), ZIP 리더 | 중 (java.util.zip → 자체 inflate) |
| `Ole2.kt` | 312 | OLE2(CFB) 리더 | 낮음(순수 바이트 연산) |
| `Dom.kt` | 76 | XML DOM 파사드 | **중상** (`javax.xml` → 멀티플랫폼 파서) |
| `Html.kt` | 79 | 이스케이프·문단 유틸 | 낮음 |
| `TextDecoder.kt` | 80 | 인코딩 자동 판별 | **중** (CP949) |
| `TextFormats.kt` | 255 | CSV/JSON/XML/HTML/코드 렌더 | 낮음 |
| `Markdown.kt` | 282 | Markdown → HTML | 낮음 |
| `DocxParser.kt` | 184 | OOXML Word | 낮음 |
| `XlsxParser.kt` | 250 | OOXML Excel | 낮음 |
| `PptxParser.kt` | 150 | OOXML PowerPoint | 낮음 |
| `LegacyDocParser.kt` | 208 | Word 97–2003 | 낮음 |
| `LegacyXlsParser.kt` | 418 | BIFF8 Excel | 낮음 |
| `LegacyPptParser.kt` | 144 | PPT 97–2003 | 낮음 |
| `HwpParser.kt` | 197 | HWP 5.0 레코드 | 낮음(단, inflate 의존) |
| `HwpxParser.kt` | 184 | HWPX XML | 낮음 |
| `EpubParser.kt` | 204 | EPUB OPF/스파인 | 낮음 |
| **합계** | **3,474** | | |

UI 측 참고 파일: `ui/HtmlTemplate.kt`(CSS/JS 템플릿), `ui/HtmlReader.kt`(WebView 설정), `ui/PdfReader.kt`(현행 PdfRenderer — 교체 대상), `ui/ZipBrowser.kt`, `ViewerViewModel.kt`, `data/RecentStore.kt`.

### 6.2 KMP 이식 작업 (JVM 의존 제거)

| JVM 의존 | 사용처 | 대체 |
|---|---|---|
| `java.util.zip.Inflater` / `ZipInputStream` | `Zip.kt`, `HwpParser.kt`, `HwpxParser.kt` | **expect/actual `Inflater`** — Android `java.util.zip.Inflater`, iOS `platform.zlib`(`inflateInit2_` with -15) cinterop. ZIP은 중앙 디렉터리 직접 파싱으로 재작성(스트리밍 `ZipInputStream` 의존 제거) |
| `java.nio.charset.Charset`(EUC-KR/CP949) | `TextDecoder.kt` | **expect/actual `decodeEucKr`** — Android `Charset.forName("x-windows-949")`, iOS `CFStringConvertEncodingToNSStringEncoding(kCFStringEncodingEUC_KR)` + `NSString(data:encoding:)` |
| `javax.xml.parsers.DocumentBuilderFactory`, `org.w3c.dom` | `Dom.kt`(DOCX/XLSX/PPTX/HWPX/EPUB) | 멀티플랫폼 XML 파서(`xmlutil`) 또는 자체 경량 DOM. **`Dom` 파사드 API(`parse`, `descendants`, `attr`) 유지** → 호출부 수정 최소화 |
| `java.util.Base64` | `EpubParser.kt` | 공용 Base64 인코더(약 40줄) |
| `java.io.ByteArrayInputStream/OutputStream` | `Zip.kt`, `Dom.kt` | `ByteArray` + 인덱스 기반 리더 |
| `java.util.Locale` | `HwpParser.kt` 등 | `lowercase()`/`uppercase()`(공용) |

**작업 순서**: ① `shared` 모듈 생성, 소스 이동 ② Android 타깃 컴파일 성공(동작 동일) ③ `expect/actual` 도입 ④ iOS 타깃 컴파일 ⑤ 골든 테스트로 결과 HTML 동일성 확인.

**예상 규모**: 코어 이식 3~5일, iOS UI 10~15일, 광고 2일, 스토어 준비 3~5일(Claude Code 병행 기준).

### 6.3 iOS 노출 방식

- `shared` → `OmniCore.xcframework`(iosArm64, iosSimulatorArm64), Gradle `embedAndSignAppleFrameworkForXcode`.
- Swift 파사드(권장): sealed 클래스 대신 평면 구조체로 노출.

```swift
struct OmniRenderResult {
    enum Kind { case html, pdf, image, archive, unsupported }
    let kind: Kind
    let title: String
    let bodyHtml: String
    let plainText: String
    let notices: [String]
    let tabs: [(String, String)]
    let payload: Data          // pdf/image 바이트
    let archiveEntries: [(String, Int64, Bool)]
    let errorMessage: String?
}

enum OmniEngine {
    static func render(name: String, data: Data) -> OmniRenderResult  // 동기, 백그라운드에서 호출
    static func loadArchiveEntry(archive: Data, path: String) -> OmniRenderResult
}
```

### 6.4 회귀 테스트 자산

- 픽스처: Apache POI test-data(`SampleDoc.doc`, `SampleSS.xls`, `SampleShow.ppt`, `SampleDoc.docx`, `SampleSS.xlsx`, `SampleShow.pptx`), pyhwp fixtures(`aligns.hwp`, `charshape.hwp`, `headerfooter.hwp`), 합성 EPUB/HWPX/ZIP, CP949 CSV, 100만 줄 로그.
- 방식: `commonTest`에서 픽스처 → `parse()` → **정규화된 HTML 스냅샷** 비교(공백·순서 고정). 이식 전/후 결과가 동일해야 한다.
- 회귀 기준: 텍스트 추출 문자 수 ±0, 표 개수 동일, 예외 0.

### 6.5 코어 유지 규칙

1. `commonMain`에서 `android.*`, `java.*`, `platform.*` import 금지(린트 규칙 또는 CI grep).
2. 파서는 **바이트 입력만** 받는다(파일 경로·URI 금지).
3. 새 포맷 추가 시 `DocFormat` + `DocumentEngine.detect` + 파서 + 픽스처 + 스냅샷을 한 커밋에.
4. 파서는 절대 네트워크·스레드·시간에 의존하지 않는다(결정적 출력).

---

## 7. 광고(수익화) 명세

### 7.1 확정 정책

| 항목 | 값 |
|---|---|
| 네트워크 | Google AdMob |
| 형식 | **전면 광고(Interstitial)** — 동영상 소재 포함 가능. 보상형 아님 |
| 빈도 | **문서 10회 열람마다 1회** (10, 20, 30…) |
| 카운터 | 영구(앱 재시작·업데이트 후에도 유지). 기기 로컬 저장 |
| 표시 시점 | 문서 콘텐츠가 **화면에 표시된 뒤**(로딩 중·전환 중 금지) |
| 실패 시 | 문서 열람 계속. 광고는 다음 기회에 |
| 오프라인/비행기 모드 | 광고 요청 생략, 열람 정상. 카운터는 그대로 누적, 차례가 오면 "대기" 상태로 보류 |
| 앱 시작 시 광고 | **금지**(정책·UX) |
| 1회 세션 최대 | 제한 없음(10회 단위 규칙 그대로) |

### 7.2 카운터 상태 머신

상태(로컬 저장): `openCount: Long`, `pendingShow: Boolean`, `lastShownAt: Long`, `lastSessionId: String?`

```kotlin
// shared/commonMain — 규칙은 공유, 저장/표시는 플랫폼 어댑터
class AdGate(private val store: AdStore, private val presenter: AdPresenter) {

    /** 문서가 실제로 화면에 표시된 직후 1회 호출. sessionId로 중복 호출을 무시한다. */
    fun onDocumentReady(sessionId: String) {
        if (store.lastSessionId == sessionId) return
        store.lastSessionId = sessionId
        store.openCount += 1

        if (store.openCount % 10L == 0L) store.pendingShow = true
        if (store.pendingShow) presenter.tryShow()
    }

    /** 광고가 실제로 표시되었을 때만 호출 */
    fun onAdImpression() {
        store.pendingShow = false
        store.lastShownAt = now()
        store.persist()
    }

    /** 로드 실패·표시 실패 — pendingShow 유지, 백오프 재시도 */
    fun onAdUnavailable() {
        presenter.scheduleRetry(delayMs = backoff.next())  // 5s → 20s → 60s → 300s (cap)
    }
}
```

**규칙 세부**

1. **"열람"의 정의**: 문서 파싱·렌더가 끝나 첫 콘텐츠가 표시된 순간. 열기에 실패한 경우 카운트하지 않는다.
2. **중복 방지**: `sessionId`로 화면 회전·재구성·재개 시 이중 증가를 막는다.
3. **보류는 최대 1회분**: 오프라인으로 30회 열람해도 나중에 광고를 3번 연속 보여주지 않는다(최대 1회).
4. **간격**: 마지막 노출 후 5분 이내에는 새 전면 광고를 띄우지 않는다(같은 세션에서 연속 열람 시 UX 보호). 규칙 빈도는 유지되며, 이 경우 다음 열람에서 표시.
5. **ZIP 내부 문서 열기·공유 인텐트로 열기**도 열람 1회로 센다.
6. **첫 실행 온보딩** 중에는 광고를 띄우지 않는다(카운터는 누적).

### 7.3 프리로드

- 앱 시작 직후 + 광고 닫힌 직후 + `onResume`(로드된 광고 없음)에 `load()`.
- 광고 객체는 1개만 유지(중복 로드 금지). `AdRequest`에 문서 관련 정보 금지.
- 실패 시 백오프 재시도, 최대 3회. `ERROR_CODE_NO_FILL`은 재시도 간격을 길게.
- 로드 타임아웃 10초 — 타임아웃이 열람을 막지 않는다(비동기).

### 7.4 플랫폼 구현

**Android**

```kotlin
// androidApp/build.gradle.kts
implementation("com.google.android.gms:play-services-ads:<최신 안정 버전>")  // 릴리스 시 정확한 버전 고정(동적 버전 금지)
```

```xml
<!-- AndroidManifest.xml -->
<uses-permission android:name="android.permission.INTERNET"/>
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/>
<uses-permission android:name="com.google.android.gms.permission.AD_ID"/>
<meta-data android:name="com.google.android.gms.ads.APPLICATION_ID"
           android:value="ca-app-pub-################~##########"/>
```

- `MobileAds.initialize(this) { }` — 결과와 무관하게 진행.
- 광고 단위: 전면 `ca-app-pub-.../...`. 개발 중에는 **공식 테스트 ID**(`ca-app-pub-3940256099942544/1033173712`) 사용, 테스트 기기 등록.
- 표시: `interstitialAd?.show(activity)` — Activity 없으면 표시 보류.
- `AD_ID` 권한: 사용자가 OS 설정에서 광고 ID를 재설정/삭제할 수 있음을 개인정보처리방침에 명시(Google 요구).

**iOS**

```xml
<!-- Info.plist -->
<key>NSUserTrackingUsageDescription</key>
<string>맞춤형 광고를 제공하기 위해 기기 식별자를 사용합니다. 문서 내용은 수집하지 않습니다.</string>
<key>SKAdNetworkItems</key> <!-- Google 문서의 SKAdNetwork ID 목록 전체 -->
<key>GADApplicationIdentifier</key>
<string>ca-app-pub-################~##########</string>
```

- SPM: `https://github.com/googleads/swift-package-manager-google-mobile-ads` (GoogleMobileAds).
- **ATT**: 앱 시작 직후가 아니라 **첫 문서를 연 뒤** 또는 온보딩에서 설명 후 `ATTrackingManager.requestTrackingAuthorization` 호출. 거부해도 앱 기능 100% 동작.
- **UMP(동의)**: EEA/UK 사용자에게 `ConsentInformation`으로 동의 요청(Google 요구). 동의 없으면 비맞춤 광고.
- 테스트 광고 단위: `ca-app-pub-3940256099942544/4411468910`.
- Privacy manifest(`PrivacyInfo.xcprivacy`): `NSPrivacyTracking=true`, `NSPrivacyTrackingDomains`(Google), `NSPrivacyCollectedDataTypes`(Device ID, Advertising Data, Product Interaction), 사용 API 사유(UserDefaults `CA92.1`, File timestamp `C617.1` 등).

### 7.5 광고 QA 체크리스트

- [ ] 9회째 열람: 광고 없음 / 10회째: 문서 표시 후 1회 / 11회째: 없음
- [ ] 앱 강제 종료 후 재실행 → 카운터 유지
- [ ] 비행기 모드에서 10회 열람 → 문서 정상, 광고 없음, 이후 온라인 첫 열람에서 1회 표시(보류분)
- [ ] 광고 로드 실패 강제(테스트 기기·잘못된 ID) → 열람 차단 없음
- [ ] 광고 표시 중 뒤로가기/회전 → 크래시 없음, 문서 상태 유지
- [ ] ATT 거부 상태(iOS) → 비맞춤 광고, 기능 정상
- [ ] 광고 닫은 뒤 읽던 위치 그대로

---

## 8. 출시 체크리스트

### 8.1 공통

- [ ] 앱 이름 확정(스토어 중복·상표 확인) — 예: "Omni 문서 뷰어"
- [ ] 아이콘 1024×1024(무알파, iOS) / 512×512(Play) + adaptive icon
- [ ] 스크린샷: 폰 세로·가로, 폴더블 펼침, 7"·10" 태블릿, iPad 13"
- [ ] **개인정보처리방침 URL** — 저장소 `docs/privacy.html`을 GitHub Pages로 공개(문서 내용 미수집·광고 SDK 수집 항목 명시)
- [ ] 지원 문의 이메일
- [ ] 앱 내 "정보" 화면: 버전, 오픈소스 라이선스(pdf.js, Kotlin, Compose), 개인정보처리방침 링크
- [ ] 오픈소스 고지: pdf.js(Apache-2.0), 기타 라이브러리 — `NOTICE` 파일

### 8.2 Google Play

| 항목 | 내용 |
|---|---|
| 계정 | Google Play Console 등록(1회 $25). **개인 계정이면** 2023-11-13 이후 생성 계정은 비공개 테스트 **12명·연속 14일** 필수 → 이후 "프로덕션 액세스 신청" 심사(보통 7일 이내) |
| 법인 계정 | 주식회사 레코컬쳐 명의는 **조직(Organization) 계정** — D-U-N-S 번호·사업자 확인 필요, 12/14 테스트 요건 미적용. 심사·등록에 며칠 더 걸림 |
| targetSdk | **36 (Android 16) 이상** — 2026-08-31부터 신규 앱 필수. 현재 35 → Phase 1에서 상향 |
| 빌드 | `bundleRelease` → `.aab` (Play App Signing 사용) |
| 서명 | 업로드 키(keystore) 생성·백업(분실 시 앱 업데이트 불가). `keystore.properties`는 저장소에 커밋 금지, CI 시크릿 사용 |
| 16KB 페이지 | 네이티브 라이브러리 사용 시 16KB 정렬 필수(2025-11-01부터) — pdf.js만 쓰면 해당 없음 |
| 앱 콘텐츠 | 데이터 보안(광고 ID·기기 ID 수집 신고), **광고 포함** 선언, 콘텐츠 등급(IARC 설문), 타깃층(만 13세 이상/성인), 뉴스 앱 아님 |
| 스토어 등록정보 | 간단 설명 80자, 자세히 4,000자, 스크린샷(폰 2+, 태블릿 2+), 1024×500 그래픽 이미지 |
| 테스트 트랙 | 내부 → 비공개(12명) → 프로덕션 단계적 출시(10%→50%→100%) |

### 8.3 Apple App Store

| 항목 | 내용 |
|---|---|
| 계정 | Apple Developer Program(연 $99). 개인 명의면 판매자 표시가 개인 실명, 법인은 D-U-N-S 필요 |
| SDK | **Xcode 26 + iOS 26 SDK** (2026-04-28부터 업로드 필수). 배포 타깃 iOS 16.0 권장 |
| 빌드 | Xcode Archive → App Store Connect 업로드, TestFlight(내부 100명/외부 10,000명·베타 심사) |
| 심사 주의 | ① **4.2 Minimum Functionality** — "단순 파일 뷰어"로 보이지 않도록 HWP·오프라인 파싱·ZIP 내부 열람을 심사 노트에 명시 ② **5.1.1** 개인정보처리방침·ATT 설명 ③ **2.1** 테스트 광고·플레이스홀더 금지 ④ 광고: 콘텐츠 가리는 전면 광고·오작동 유도 금지 ⑤ **4.7/5.1.2** 없음(자체 콘텐츠) |
| Info.plist | `CFBundleDocumentTypes`, `UTImportedTypeDeclarations`(hwp/hwpx), `LSSupportsOpeningDocumentsInPlace`, `UIFileSharingEnabled`, `ITSAppUsesNonExemptEncryption=NO` |
| 개인정보 | App Privacy 라벨: Identifiers(Device ID)·Usage Data(Advertising) — "Tracking: Yes" |
| 연령 등급 | 4+ (광고 포함) |
| 스크린샷 | 6.9" iPhone, 13" iPad 필수(현행 요건), 필요 시 6.5" |

### 8.4 심사 대응 문구 (초안 — 심사 노트에 그대로 사용)

> Omni is an offline document viewer. It opens PDF, Hangul (HWP/HWPX), Word, Excel, PowerPoint, EPUB, text, images and ZIP archives **entirely on-device**; no document is uploaded to any server and the app works in airplane mode. It is not a file manager or an editor: it has a single purpose — reading documents, with text selection, copy, and pinch-to-zoom. Hangul (HWP) support, which no system viewer provides, is the main reason users install it. Ads: one interstitial after every 10th document opened, never during loading, never at launch; the app remains fully usable offline with ads unavailable.

---

## 9. 로드맵 (Phase 1 → 4)

> 각 Phase는 **작업 목록 → 산출물 → 검증 기준(DoD)** 순서다. 검증 기준을 통과하지 못하면 다음 Phase로 넘어가지 않는다. Claude Code는 한 Phase 안에서 커밋을 작게 나누고, 각 커밋은 빌드·테스트가 통과해야 한다.

### Phase 1 — 기반 정비 + 공유 코어 + Android v1.1 (약 2~3주)

**목표**: Android에서 "텍스트 복사 + 핀치 줌 + 10회당 광고"가 실제로 동작하고, 스토어에 올릴 수 있는 `.aab`가 나온다.

| # | 작업 | 산출물 |
|---|---|---|
| 1.1 | 저장소를 KMP 구조로 재편(`shared/`, `androidApp/`), 기존 이력 보존, `ci/` 무수정 | `settings.gradle.kts`, 모듈 이동 커밋 |
| 1.2 | `core` → `shared/commonMain` 이동, Android 타깃 빌드 성공(동작 동일) | 빌드 로그, 스냅샷 테스트 |
| 1.3 | JVM 의존 제거: ZIP 중앙 디렉터리 리더, `expect/actual` Inflater·Charset·Base64, XML 파서 교체 | `platform/*`, 테스트 |
| 1.4 | `commonTest` 골든 테스트 도입(픽스처 12종) | 테스트 리포트 |
| 1.5 | PDF 교체: pdf.js 에셋 + `PdfWebView` + `WebViewAssetLoader`, 텍스트 선택·복사·검색 | `ui/PdfWebView.kt` |
| 1.6 | HTML WebView 핀치 줌 활성화, 더블탭 줌 JS, "전체 복사" 메뉴 | `ui/HtmlReader.kt`, `render/` |
| 1.7 | 광고: AdGate(공유 규칙) + Android AdMob, 프리로드·백오프·카운터 저장 | `ads/` |
| 1.8 | targetSdk 36, edge-to-edge 인셋, 예측 뒤로가기, 16KB 점검 | `build.gradle.kts`, 매니페스트 |
| 1.9 | 릴리스 빌드: 서명 설정, `bundleRelease`, CI에 `.aab` 아티팩트(별도 승인 후) | `.aab` |

**검증 기준**

- [ ] PDF에서 문장 드래그 → 복사 → 다른 앱에 붙여넣기 성공
- [ ] 모든 HTML 포맷에서 2손가락 핀치 줌·더블탭 줌, 선택과 충돌 없음
- [ ] 9/10/11회 열람 카운터 동작, 앱 재시작 후 유지, 비행기 모드에서 열람 정상
- [ ] Z Fold 접힘↔펼침 시 읽던 위치 유지, 크래시 0
- [ ] `./gradlew :shared:allTests :androidApp:assembleRelease :androidApp:bundleRelease` 성공
- [ ] 골든 테스트 12/12 통과, 파서 결과가 이식 전과 동일
- [ ] `aapt2 dump badging`에서 targetSdk 36, `AD_ID`·`INTERNET` 권한 확인

### Phase 2 — iOS 앱 (약 3주)

**목표**: iPhone·iPad에서 Android와 동일한 기능(포맷·선택·줌·광고)이 동작하고 TestFlight에 올라간다.

| # | 작업 | 산출물 |
|---|---|---|
| 2.1 | `shared` iOS 타깃, XCFramework 생성, Swift 파사드(`OmniEngine`) | `OmniCore.xcframework` |
| 2.2 | SwiftUI 앱 골격: 홈(최근 문서·파일 열기), 리더, ZIP 탐색, 설정 | `iosApp/` |
| 2.3 | WKWebView 렌더러(오프라인·CSP·스크립트 브리지) | `DocumentWebView.swift` |
| 2.4 | PDFKit 리더(선택·복사·검색·줌·암호) | `PdfReaderView.swift` |
| 2.5 | 이미지·ZIP 뷰어, security-scoped bookmark 최근 문서 | `RecentsStore.swift` |
| 2.6 | Document Types/UTI, Open in place, 파일 공유 | `Info.plist` |
| 2.7 | AdMob(iOS) + ATT + UMP + 공유 AdGate | `AdService.swift` |
| 2.8 | Privacy manifest, 개인정보처리방침 링크, 라이선스 | `PrivacyInfo.xcprivacy` |
| 2.9 | TestFlight 업로드(내부 100명) | 빌드 번호 |

**검증 기준**

- [ ] iPhone·iPad에서 PDF/HWP/DOCX/XLSX/PPTX/EPUB/ZIP 열기, 선택·복사·줌
- [ ] 파일 앱 "Omni로 열기", 다른 앱 공유 시트에서 열기
- [ ] ATT 거부 상태에서 모든 기능 정상, 광고는 비맞춤
- [ ] 카운터 10회 규칙 iOS에서도 동일
- [ ] iPad 분할 화면·회전에서 레이아웃 정상
- [ ] TestFlight 설치·실행 성공, 크래시 0

### Phase 3 — 품질·다기기·성능 (약 2주)

| # | 작업 |
|---|---|
| 3.1 | 기기 매트릭스(§10.3) 전 항목 수동 테스트, 스크린샷 첨부 |
| 3.2 | 대용량·악성 파일: 500쪽 PDF, 100MB ZIP, zip bomb, 손상 파일, CP949 CSV |
| 3.3 | 성능 목표(§5.8) 측정 및 개선(페이지 윈도우, 행 창, 이미지 다운샘플) |
| 3.4 | 접근성: TalkBack·VoiceOver로 문서 읽기, 48dp 터치, 대비 |
| 3.5 | 다국어: 한국어·영어 문자열 정리(하드코딩 제거) |
| 3.6 | 자동화: Android 계측 테스트(열기·카운터), iOS XCUITest(열기), 스냅샷 테스트 |
| 3.7 | 프라이버시 검증: 네트워크 프록시로 문서 로딩 시 외부 요청 0건 확인(광고 제외) |

**검증 기준**: §10.3 표 100%, 크래시 0, ANR 0, 성능 목표 90% 이상 달성, 접근성 치명 결함 0.

### Phase 4 — 스토어 출시 (약 2~3주, 심사 대기 포함)

| # | 작업 |
|---|---|
| 4.1 | 스토어 자산 제작(아이콘·스크린샷·설명·키워드) |
| 4.2 | 개인정보처리방침·지원 페이지 공개(GitHub Pages) |
| 4.3 | Play 내부 테스트 → 비공개 테스트 12명·14일(개인 계정인 경우) → 프로덕션 신청 |
| 4.4 | App Store 심사 제출(심사 노트 §8.4), 거절 시 대응 |
| 4.5 | 단계적 출시(10%→50%→100%), 크래시·ANR 모니터링 |
| 4.6 | 출시 후 2주: 리뷰 대응, v1.1 백로그 확정 |

**v1.1 후보(출시 후)**: 구문 강조, HWP 표 병합/이미지, PDF 목차 패널, EPUB 테마, Android PDFium 전환, iPad 키보드 단축키, 문서 내 링크 열기 옵션.

---

## 10. 테스트 계획

### 10.1 단위·골든 (공유 코어)

| 대상 | 케이스 |
|---|---|
| `DocumentEngine` | 확장자/시그니처 불일치, 확장자 없음, 손상 ZIP/OLE |
| 각 파서 | 정상 1 + 손상 1 + 특이 1(빈 문서, 표만, 그림만) |
| `TextDecoder` | UTF-8 BOM, CP949, UTF-16LE/BE, Latin-1 혼합 |
| `Zip` | 중첩 3단계, 암호 ZIP, zip bomb(압축비 1000:1), 파일명 CP949 |
| `AdGate` | 9/10/11회, 중복 sessionId, 오프라인 보류, 5분 간격 |

### 10.2 UI·통합

- Android: Compose UI 테스트(홈→열기→리더), 계측 테스트(카운터 리셋 상태에서 10회 열기), WebView JS 브리지 테스트.
- iOS: XCUITest(파일 열기·복사·줌), 스냅샷(폰/패드, 라이트/다크).

### 10.3 기기 매트릭스 (Phase 3 필수)

| # | 기기 | 해상도/특성 | 확인 항목 |
|---|---|---|---|
| 1 | Galaxy Z Fold8 (접힘) | 6.5" 좁은 폭 | 표 가로 스크롤, 글자 크기, 회전 |
| 2 | Galaxy Z Fold8 (펼침) | 8" 정사각에 가까움 | 2단 레이아웃, 위치 유지 |
| 3 | Pixel 9 | 6.3" | 기본 동작 전 포맷 |
| 4 | Galaxy Tab S10 | 11" | 3단 레이아웃, 목차 패널 |
| 5 | 8" 태블릿 | 저해상도 | 텍스트 잘림 없음 |
| 6 | iPhone 17 Pro | 6.3" | 전 포맷, ATT |
| 7 | iPhone SE | 4.7" 작은 화면 | 툴바 겹침, 표 |
| 8 | iPad Pro 13" | 대화면 | 분할 화면, Stage Manager |
| 9 | iPad mini | 8.3" | 회전, 줌 |
| 10 | Android 8.0 기기 | 최소 지원 | HEIC 안내, 크래시 없음 |

### 10.4 보안·프라이버시

- 문서 로딩 중 네트워크 요청 0건(프록시 캡처, 광고 도메인 제외).
- 악성 HTML/SVG/XML: 스크립트 실행·외부 리소스 로드 0건(XSS 픽스처).
- 경로 조작 ZIP(`../../etc`) 무시.
- 클립보드 외 문서 데이터 유출 경로 없음.

---

## 11. 운영·모니터링

| 항목 | 방법 |
|---|---|
| 크래시 | Play Vitals, Xcode Organizer (또는 Firebase Crashlytics — 문서 정보 마스킹 전제) |
| 리뷰 | 주 1회 스토어 리뷰 확인, 반복 불만은 v1.1 우선순위 |
| 광고 | AdMob 콘솔 eCPM·노출·무효 트래픽 경고 확인 |
| 업데이트 | Android target API 상향 주기(매년 8월), iOS SDK 요건(매년 봄) |
| 키 관리 | 업로드 키스토어·Apple 인증서 백업, 1Password 등 금고 보관 |

---

## 부록 A. Claude Code 작업 지시문 (복붙용)

> **Phase 1 시작**
> `docs/DEVELOPMENT_SPEC.md`를 읽고 Phase 1을 시작해. §5.2 구조로 모듈을 재편하되 `ci/`와 기존 동작은 유지해. 각 작업(1.1~1.9)마다 커밋하고, 끝나면 §9 Phase 1 검증 기준을 실제로 실행해서 결과를 표로 보고해. 파서 골든 테스트가 이식 전후 동일한지 반드시 확인해.

> **PDF 교체**
> §2.3 사양대로 pdf.js 셸을 구현해. `WebViewAssetLoader`로 PDF 바이트를 제공하고, 텍스트 레이어·선택·복사·검색·핀치 줌·더블탭 줌을 넣어. 네트워크 차단 화이트리스트를 코드로 강제하고, 실패 시 PdfRenderer 폴백을 남겨.

> **광고**
> §7의 AdGate 규칙을 `shared/commonMain`에 구현하고 Android AdMob을 연결해. 카운터는 DataStore에 영구 저장, 프리로드·백오프·5분 간격·보류 1회 규칙을 지켜. 오프라인·로드 실패에서 열람이 절대 막히지 않는지 테스트로 증명해.

> **iOS**
> §5.3·§6.3대로 XCFramework를 만들고 SwiftUI 앱을 구현해. PDFKit·WKWebView·Document Types·ATT·UMP를 §2.3·§3.5·§7.4 사양대로. 시뮬레이터 빌드 + TestFlight 업로드 스크립트까지.

> **출시**
> §8 체크리스트를 하나씩 실제로 처리하고, 각 항목의 증빙(스크린샷·콘솔 캡처·명령 출력)을 `docs/release/{platform}.md`에 남겨.

## 부록 B. 코드·커밋 규칙

- Kotlin: `ktlint` 기본, 공개 API에 KDoc, `core`는 순수 함수 유지.
- Swift: SwiftFormat, `@MainActor` UI, `Sendable` 준수.
- 커밋: `feat(shared): ZIP 중앙 디렉터리 리더로 교체` 형식( Conventional Commits, 한국어 본문 허용).
- 금지: `ci/` 무단 수정, 시크릿·키스토어 커밋, 문서 바이트의 외부 전송 코드, 광고가 로딩을 블록하는 코드.

## 부록 C. 참고 자료

- pdf.js: https://mozilla.github.io/pdf.js/
- PDFKit: https://developer.apple.com/documentation/pdfkit
- PDFium: https://pdfium.googlesource.com/pdfium/
- Google Mobile Ads(Android): https://developers.google.com/admob/android/quick-start
- Google Mobile Ads(iOS): https://developers.google.com/admob/ios/quick-start
- Play target API 요건: https://support.google.com/googleplay/android-developer/answer/11926878
- Play 신규 개인 계정 테스트 요건(12명/14일): https://support.google.com/googleplay/android-developer/answer/14151465
- Apple SDK 최소 요건(Xcode 26): https://developer.apple.com/news/upcoming-requirements/
- HWP 5.0 파일 구조: 한글 문서 파일 형식 공개 문서(한글과컴퓨터)

## 부록 D. 결정 기록(ADR 요약)

| # | 결정 | 대안 | 이유 | 되돌릴 조건 |
|---|---|---|---|---|
| D1 | KMP 코어 + 네이티브 UI | Flutter, Compose MP | 파서 재사용·네이티브 선택/줌 | iOS UI 화면 10개 초과 시 CMP 검토 |
| D2 | Android PDF = pdf.js | PDFium 직접, 상용 SDK | 텍스트 레이어 기본 제공, 무료, 네이티브 라이브러리 부담 없음 | 500쪽+ 스크롤 성능 미달 시 PDFium |
| D3 | iOS PDF = PDFKit | pdf.js | 내장·최상 품질·구현 최소 | 없음 |
| D4 | 광고 = 전면 1종, 10회당 1회 | 배너, 보상형 | 사용자 지정, 읽기 흐름 방해 최소 | 정책 위반·수익 미달 시 재검토 |
| D5 | HTML 렌더 = 파서가 만든 HTML 문자열 | 블록 모델 + 네이티브 위젯 | 기존 자산 재사용, 두 플랫폼 동일 결과 | 편집 기능 요구 시 재설계 |
| D6 | 포맷 추가는 v1.1 이후 | — | P1(단일 기능) 유지 | — |
