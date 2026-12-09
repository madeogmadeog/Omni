# 검증 기록 (v1.0.0)

이 문서는 빌드 시점에 실제로 확인한 내용만 적습니다.

## 1. 빌드 검증

| 항목 | 결과 |
|---|---|
| `./gradlew assembleDebug` | 성공 · `app-debug.apk` 16.2 MB |
| `./gradlew assembleRelease` (릴리스 키 주입) | 성공 · `app-release.apk` 10.4 MB |
| `apksigner verify --print-certs` | 통과 · `CN=AllDoc Viewer, OU=Mobile, O=AllDoc, L=Seoul, C=KR` |
| `aapt2 dump badging` | `com.pickle.alldocviewer` versionCode 1 / versionName 1.0.0, minSdk 26, targetSdk 35, label `다봐 뷰어` |
| 권한 | `READ_EXTERNAL_STORAGE`(maxSdk 32)만 존재 · **INTERNET 없음** |
| 인텐트 필터 | `VIEW` (`*/*`+content/file, 20여 MIME), `SEND`, `SEND_MULTIPLE` 확인 |

## 2. 파서 검증 (JVM, 실제 파일)

`core/` 파서는 Android API를 쓰지 않으므로 Kotlin/JVM에서 직접 실행해 결과 HTML을 확인했습니다.

| 파일 | 형식 | 결과 |
|---|---|---|
| `SampleDoc.doc` (Apache POI test-data) | Word 97-2003 | 본문·제목 추출 정상 |
| `SimpleHeadThreeColFoot.doc` | Word 97-2003 | 2페이지 본문 정상 |
| `SampleSS.xls` | Excel BIFF8 | 시트 3개, 셀 값·시트명 정상 |
| `SampleShow.ppt` | PowerPoint 97-2003 | 슬라이드 2장 텍스트 정상 |
| `aligns.hwp`, `charshape.hwp`, `headerfooter.hwp` (pyhwp fixtures) | HWP 5.0 | 압축 해제·문단 33개·표 16개 텍스트 추출 정상 |
| `SampleDoc.docx` | DOCX | 문단·제목·표 정상 |
| `SampleSS.xlsx` | XLSX | 시트 3개·공유 문자열·날짜(45999→2025-12-08) 정상 |
| `SampleShow.pptx` | PPTX | 슬라이드 2장·발표자 노트 정상 |
| 합성 EPUB3 | EPUB | 챕터 2개·목차·이미지 data URI 정상 |
| 합성 HWPX | HWPX | 문단·탭·줄바꿈·표 정상, 메타데이터 제목 표시 |
| Markdown/CSV(EUC-KR)/JSON/XML/TXT/코드/ZIP | 텍스트 계열 | 렌더링·인코딩 자동 감지·압축 내부 문서 열기 정상 |

## 3. 하지 못한 검증

- 이 작업 환경에는 KVM/에뮬레이터가 없어 **실기기 UI 실행은 확인하지 못했습니다.** 컴파일·리소스 링크·서명·매니페스트까지는 실제 빌드로 확인했습니다.
- CI 워크플로우는 GitHub App `workflows` 권한이 없어 실행 전입니다. (`ci/build-apk.yml` 참고)

## 4. 실기기 확인 체크리스트

1. APK 설치 → 홈에서 “문서 열기”로 PDF·HWP·DOCX 각각 열기
2. 카카오톡/메일 첨부에서 “다른 앱으로 열기” → 다봐 뷰어 선택
3. PDF: 핀치 줌, 페이지 슬라이더 이동, 야간 반전
4. Excel: 시트 탭 전환, 표 가로 스크롤
5. 문서 검색: 단어 입력 → 하이라이트·이전/다음 이동
6. 글자 크기 슬라이더 → 본문 즉시 반영, 앱 재시작 후 유지
7. ZIP 열기 → 내부 DOCX 탭 → 바로 표시, 뒤로가기로 ZIP 목록 복귀
