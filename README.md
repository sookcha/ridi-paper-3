# 리디페이퍼 3 (E60QU0) 안드로이드 8.0 포팅

리디페이퍼 3(보드명 `E60QU0`, i.MX6SoloLite)에 안드로이드 8.0(Oreo)을 올리는 프로젝트입니다.

## 동작 확인된 기능

- 안드로이드 8.0 부팅
- E-Ink 디스플레이
- 터치
- Wi-Fi
- 절전(슬립)
- 전원 끄기

> ⚠️ 이 프로젝트를 사용하여 발생하는 모든 문제의 책임은 사용자에게 있습니다.
> 이 저장소의 이미지와 설정은 리디페이퍼 3 전용입니다. 다른 기기(예: 리디페이퍼 프로)에는 사용하지 마세요.

## 구성

| 경로 | 내용 |
| --- | --- |
| `android-device/e60qu0/` | 안드로이드 기기 설정, 런처(Paper Launcher), 설정 앱(Reader Settings) |
| `android/` | 안드로이드 소스 트리에 적용할 패치와 매니페스트 |
| `kernel/` | 리눅스 4.9 커널 패치와 디바이스 트리 (E-Ink, 전면광, Wi-Fi 등) |
| `display-switch/` | E-Ink 디스플레이 관련 패치 |
| `tools/` | 소스 동기화, 빌드, 부트 이미지 생성, 백업 스크립트 |
| `tests/` | 도구 테스트 |
| `sources/` | 외부 저장소 (git 서브모듈) |

## 빌드

```sh
git submodule update --init
./tools/sync-android.sh        # 안드로이드 소스 받기 (android-oreo/)
ANDROID=1 ./tools/build-kernel.sh
./tools/build-wifi-module.sh
./tools/build-oreo.sh
./tools/pack-android.sh
python3 -m unittest discover -s tests -v
```

E-Ink 웨이브폼은 저작권 때문에 저장소에 포함하지 않습니다. 빌드할 때 본인 기기의 백업에서 가져옵니다
(`tools/stage-waveform.py`). 기기 백업(`stock/`)과 빌드 결과물(`artifacts/`)도 저장소에 올리지 않습니다.

## 출처

일부 파일은 아래 저장소에서 가져왔거나, 그 내용을 바탕으로 수정한 것입니다.

- [INO-33/ridi-paper-pro](https://github.com/INO-33/ridi-paper-pro): 리디페이퍼 프로 안드로이드 8.0 포팅.
  안드로이드 소스 매니페스트와, 이를 바탕으로 수정한 안드로이드 패치(`android/patches/`)
- [INO-33/ridi-paper-pro-linux-kernel](https://github.com/INO-33/ridi-paper-pro-linux-kernel): 기반 리눅스 4.9 커널
- [ridi/linux-ridipaper](https://github.com/ridi/linux-ridipaper): 리디 공식 커널 소스.
  Wi-Fi 드라이버(RTL8821CS, `prebuilt/8821cs.ko`)와 E-Ink 및 하드웨어 설정 참고
- [ridi/uboot-ridipaper](https://github.com/ridi/uboot-ridipaper): 리디 공식 U-Boot 소스

이 프로젝트는 리디(RIDI)와 관련이 없는 비공식 프로젝트입니다.

## 라이선스

- 이 프로젝트에서 새로 작성한 코드와 문서: [Apache License 2.0](LICENSES/Apache-2.0.txt)
- 기존 파일을 수정한 패치와 파일은 원본 파일의 라이선스를 따릅니다.
  리눅스 커널과 Realtek 드라이버(`kernel/`, `8821cs.ko`)는 GPL-2.0,
  AOSP와 NXP 소스 패치(`android/patches/`)는 각 원본 라이선스를 따릅니다.
- 기기에서 나온 파일(E-Ink 웨이브폼, 순정 이미지, 리디 상표와 로고)은 포함하지 않으며,
  어떤 라이선스도 부여하지 않습니다.

자세한 내용은 [LICENSE](LICENSE)를 참고하세요.
