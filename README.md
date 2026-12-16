# 그 뭐지 (LinkBox)

유튜브·인스타·네이버 블로그·페이스북 등의 공유 링크를 저장하고, 내용을 분석·요약해서 검색하기 쉽게 관리하는 안드로이드 앱.

## 설치
`그뭐지-1.1.0.apk`를 휴대폰으로 옮겨 실행 → "출처를 알 수 없는 앱 설치" 허용.

## 빌드
```
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest   # 단위 테스트 + 화면 스크린샷(screenshots/)
```
- `linkbox-release.jks` + `keystore.properties` = 앱 서명 키. **잃어버리면 같은 앱으로 업데이트 설치가 안 됩니다.** 안전한 곳에 보관하세요.

## 구조
- `data/` Room DB(링크·모음·연결), 검색 쿼리, 내보내기 형식(.linkbox.json), 저장소
- `fetch/` 링크 정리(UrlUtils), 페이지 분석·생존 확인(MetadataFetcher), 3줄 요약(ML Kit GenAI / 핵심 문장 추출)
- `work/` 백그라운드 분석·주간 링크 확인(WorkManager)
- `widget/` 홈 화면 위젯(Glance)
- `ui/` 화면(Compose): 목록, 모음, 상세, 설정, 공유 받기 창
