# 그 뭐지 (LinkBox)

유튜브·인스타·네이버 블로그·페이스북 등의 공유 링크를 저장하고, 내용을 분석·요약해서 검색하기 쉽게 관리하는 안드로이드 앱.

## 설치
`그뭐지-1.3.0.apk`를 휴대폰으로 옮겨 실행 → "출처를 알 수 없는 앱 설치" 허용.

## 빌드
```
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest   # 단위 테스트 + 화면 스크린샷(screenshots/)
```
- `linkbox-release.jks` + `keystore.properties` = 앱 서명 키. **잃어버리면 같은 앱으로 업데이트 설치가 안 됩니다.** 안전한 곳에 보관하세요.

## 구조
- `data/` Room DB(링크·모음·연결), 검색 쿼리, 내보내기 형식(공유: 웹페이지 .html, 백업: .linkbox.json), 저장소
- `fetch/` 링크 정리(UrlUtils), 페이지 분석·생존 확인(MetadataFetcher), 3줄 요약(ML Kit GenAI / 핵심 문장 추출)
- `work/` 백그라운드 분석·주간 링크 확인(WorkManager)
- `widget/` 홈 화면 위젯(Glance)
- `ui/` 화면(Compose): 목록, 모음, 상세, 설정, 공유 받기 창

## 링크 공유

- **웹페이지로 공유**: 링크들을 HTML 파일 한 장으로 보냅니다. 앱이 없어도 브라우저에서 카드 목록으로 보이고(검색 가능), 그 뭐지로 열면 모음·태그·요약까지 한 번에 가져옵니다. 데이터는 페이지 안 `<script type="application/json" id="linkbox-data">`에 들어 있습니다. 페이지의 "그 뭐지에 저장하기" 버튼은 같은 데이터를 압축해 `geumwoji://import?d=…` 링크(안드로이드에서는 `intent://` 형식)로 앱에 넘기고, 앱은 가져오기 전에 확인 창을 띄웁니다.
- **웹페이지 + 앱 설치 파일**: 앱이 없는 사람을 위해 설치 파일(APK를 zip으로 묶은 것, 설치방법.txt 포함)을 함께 보냅니다. 메신저가 .apk 전송을 막는 경우가 많아 zip으로 보냅니다. 설정 → "그 뭐지 설치 파일 보내기"로 따로 보낼 수도 있어요.
- **텍스트로 공유**: 제목과 주소만 메시지로 보냅니다.
