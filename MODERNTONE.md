# Moderntone для Minecraft 1.21.11

Локальный форк [MeteorDevelopment/baritone](https://github.com/MeteorDevelopment/baritone/tree/1.21.11) от коммита 048a403d. Лицензия [LGPL](LICENSE). Ветка разработки — moderntone.

## Сборка на Windows

Нужны JDK 21 и доступ к Maven и серверам Minecraft при первой сборке. Из корня проекта в PowerShell выполните

```powershell
.\scripts\moderntone.ps1
```

Скрипт выбирает JDK 21 из JAVA_HOME или Program Files\Java, запускает тесты и собирает Fabric через Gradle Wrapper 8.7. Для другого расположения укажите параметр -Jdk 'D:\Java\jdk-21'. Для запуска только тестов укажите -Tasks ':test'. После выхода скрипт восстанавливает JAVA_HOME.

На других платформах с JDK 21 выполните `./gradlew :test :fabric:remapJar`. Отчёт JUnit находится в build/reports/tests/test/index.html.

## Установка

В отдельном профиле Fabric 1.21.11 с Loader 0.18.1 поместите в mods файл из fabric/build/libs с окончанием -SNAPSHOT.jar. Варианты dev и dev-shadow предназначены для разработки. Уберите из профиля другие сборки Baritone с тем же идентификатором baritone-meteor. Сохраните копию baritone/settings.txt перед проверкой старого профиля.

[Команды Baritone](USAGE.md) · [Возможности](FEATURES.md) · [Документация исходного проекта](README.md)
