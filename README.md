# 일목 (Ilmok)

여러 Asana 프로젝트에서 내 업무를 모아 보는 한국어 데스크톱 앱입니다. 로컬 SQLite에 업무함과 보고 이력을 보관하며, 창을 닫으면 트레이에서 추적을 계속합니다.

## 데스크톱 실행

JDK 21과 저장소의 Gradle Wrapper를 사용합니다. Windows PowerShell에서 저장소 루트로 이동해 실행하세요.

```powershell
.\gradlew.bat :desktopApp:run
```

macOS와 Linux에서는 `./gradlew :desktopApp:run`을 사용합니다. Windows 실행 폴더를 만들려면 `.\gradlew.bat :desktopApp:createDistributable`을 실행한 뒤 `app/desktopApp/build/compose/binaries/main/app/Ilmok/Ilmok.exe`를 엽니다. 앱에는 실행 폴더 전체가 필요합니다.

## 첫 연결

1. [Asana 개발자 콘솔](https://app.asana.com/0/my-apps)에서 개인 액세스 토큰을 만듭니다.
2. 일목의 **설정 → Asana 연결**에서 토큰을 입력하고 표시된 사용자 이름을 확인합니다. 토큰은 OS 자격 증명 저장소에 보관합니다.
3. **프로젝트 추가**에서 워크스페이스, 프로젝트, 섹션을 차례로 고릅니다. 여러 프로젝트를 추가할 수 있습니다. 전체 섹션을 선택하면 이후 생성되는 섹션도 추적합니다.
4. 프로젝트별로 **즉시 알림** 또는 **보고함에만 모으기**를 고르고 저장합니다. 첫 정상 조회에서 기존 업무가 나타납니다. 이후 기본 조회 간격은 프로젝트별 조회 완료 후 60초입니다.
5. **업무함 → 뷰 편집·저장**에서 프로젝트별 섹션과 완료 상태를 조합합니다. 마지막으로 연 뷰는 다음 실행에서 복원됩니다. **보고함**에서 항목을 열면 읽음 처리됩니다.

첫 조회 후 프로젝트에 처음 등장한 이슈가 내 담당이고 추적 섹션에 속하며 미완료일 때 보고를 만듭니다. 재할당과 섹션 이동은 업무함에 반영합니다. 중간 페이지 오류 시 마지막 정상 상태를 유지합니다. 앱이 종료된 사이 들어왔다가 사라진 이슈는 폴링에서 확인할 수 없습니다.

개발 실행에서는 `ILMOK_ASANA_TOKEN` 환경변수로도 연결할 수 있습니다. 환경변수로 주입한 토큰은 해당 실행에서만 사용합니다. 테스트와 웹 샘플에는 토큰이 필요하지 않습니다. 화면과 트레이는 OS 언어가 한국어이면 한국어로, 그 외에는 영어로 표시됩니다.

## Claude Code 요약

PC에 Claude Code를 설치하고 터미널에서 로그인한 뒤, 원하는 프로젝트에서 **새 이슈의 제목과 본문을 Claude Code로 요약**을 켜고 프롬프트를 편집합니다. 일목은 로컬 CLI에 제목·본문·지시를 표준 입력으로 전달합니다. API 요청은 사용자의 Claude Code 인증과 서비스 설정을 따릅니다. 도구가 비활성화된 비대화형 세션을 사용합니다.

실행 파일을 자동으로 찾지 못하면 `ILMOK_CLAUDE_PATH`에 실제 실행 파일의 절대 경로를 설정하고 앱을 다시 엽니다. Windows에서는 `claude.exe`를 지정합니다. 여러 추적 프로젝트의 요약 허용 여부나 프롬프트가 다르면 보고함에서 지시를 확인해 개별 실행할 수 있습니다. 실행 오류와 재시도 이력은 해당 보고에 남습니다.

## 개발과 검증

공통 UI의 색상, 타이포그래피, 컴포넌트와 반응형 배치 규칙은 [일목 디자인 시스템](ui/DESIGN.md)에서 확인할 수 있습니다.

| 모듈 | 위치와 역할 |
| --- | --- |
| `:core` | `core/`의 순수 판정 규칙, 동기화·요약 계약 |
| `:ui` | `ui/`의 공통 Compose 업무함·보고함·설정 및 웹 샘플 |
| `:desktopApp` | `app/desktopApp/`의 Asana 어댑터, Room, OS 연동 및 CLI |
| `:app:webApp` | 가상 QA 8건으로 실행하는 브라우저 진입점 |
| `:app:androidApp` | 공통 UI를 사용하는 Android 진입점. minSdk 26 |

```powershell
.\gradlew.bat :core:jvmTest :ui:jvmTest :desktopApp:test
.\gradlew.bat :app:webApp:wasmJsBrowserDevelopmentRun
.\gradlew.bat :app:androidApp:assembleDebug
```

테스트는 로컬 가짜 Asana 서버, 임시 Room DB, 가짜 CLI를 사용합니다. 앱 DB는 사용자 홈의 `.ilmok/ilmok.db`에 생성됩니다. 완전히 종료하려면 트레이 메뉴에서 **종료**를 선택합니다. 시스템 트레이가 없는 환경에서는 창을 닫으면 종료합니다.

[MIT 라이선스](LICENSE)
