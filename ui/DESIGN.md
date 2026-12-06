# 일목 디자인 시스템

일목은 Material 3를 바탕으로 업무 제목, 선택 상태, 다음 행동이 잘 보이는 데스크톱 업무함을 구성한다. 화면은 OS의 라이트·다크 설정을 따른다.

## 색상과 글자

| 용도 | 시스템 역할 | 적용 예 |
| --- | --- | --- |
| 작업 영역과 패널 | `background`, `surface`, `outlineVariant` | 회색 바탕 위의 목록, 상세, 설정 패널 |
| 선택과 주요 동작 | `primary`, `primaryContainer`, `onPrimaryContainer` | 선택한 업무·저장 뷰, 저장 버튼, AI 요약 영역 |
| 정보의 위계 | `onSurface`, `onSurfaceVariant` | 업무 제목, 프로젝트·섹션과 날짜 |
| 오류 | `errorContainer`, `onErrorContainer` | 연결 실패 배너와 프로젝트별 오류 |

페이지 제목은 `headlineMedium`, 패널 제목은 `titleMedium`, 업무 제목은 `titleSmall`, 날짜와 보조 설명은 `bodySmall`을 사용한다. 한글 제목은 목록에서 두 줄까지 허용하고 상세에서 전체를 표시한다. 테마·간격·최소 폭의 기준값은 [Theme.kt](src/commonMain/kotlin/com/darkmatter/ilmok/design/Theme.kt)에 있다.

## 화면 구성

- 왼쪽 탐색 영역에는 업무함·보고함, 저장한 뷰, 설정을 배치한다. 업무함과 보고함은 목록 행과 검색 도구를 공유한다. 마감일과 감지 시각은 같은 열에 정렬한다.
- 창이 1024dp 이상이면 선택한 업무의 상세를 오른쪽에 표시한다. 그보다 좁으면 목록과 상세 사이를 이동한다. 740dp 미만에서는 탐색 메뉴에서 화면과 저장한 뷰를 고른다.
- 설정은 계정 연결과 프로젝트 추적을 패널로 묶는다. 새 프로젝트의 워크스페이스·프로젝트·섹션을 고르는 동안에는 편집 중인 항목에 집중할 수 있게 한다.

## 컴포넌트 사용

공통 패널, 제목, 배지, 탐색 항목, 검색 필드, 버튼과 오류 배너는 [Components.kt](src/commonMain/kotlin/com/darkmatter/ilmok/design/Components.kt)에 있다. 아이콘은 [Symbols.kt](src/commonMain/kotlin/com/darkmatter/ilmok/design/Symbols.kt)의 선 굵기와 크기를 따른다. 아이콘만 있는 버튼에는 용도를 설명하는 현지화된 이름을 전달한다.

새 화면은 이 컴포넌트를 먼저 조합한다. 색상이나 치수가 새로 필요하면 두 테마와 좁은 창에서의 동작을 함께 정의한다. 사용자 문구는 한국어·영어 문자열 리소스에 같은 키로 추가한다.
