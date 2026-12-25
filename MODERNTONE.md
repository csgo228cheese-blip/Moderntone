# Moderntone для Minecraft 1.21.11

Локальный форк [MeteorDevelopment/baritone](https://github.com/MeteorDevelopment/baritone/tree/1.21.11) от коммита 048a403d. Лицензия [LGPL](LICENSE). Ветка разработки — moderntone.

## Сборка на Windows

Нужны JDK 21 и доступ к Maven и серверам Minecraft при первой сборке. Из корня проекта в PowerShell выполните

```powershell
.\scripts\moderntone.ps1
```

Скрипт выбирает JDK 21 из JAVA_HOME или Program Files\Java, запускает тесты и собирает Fabric через Fabric Loom 1.15.5 и Gradle Wrapper 9.4.0. Для другого расположения укажите параметр -Jdk 'D:\Java\jdk-21'. Для запуска только тестов укажите -Tasks ':test'. После выхода скрипт восстанавливает JAVA_HOME.

На других платформах с JDK 21 выполните `sh scripts/loom/gradlew -p scripts/loom :test :remapJar`. Отчёт JUnit находится в scripts/loom/build/reports/tests/test/index.html. Корневая сборка Gradle 8.7 с Unimined сохранена для сравнения с upstream. При упаковке она сообщает об ошибках сопоставления классов Mixin.

## Установка

В отдельном профиле Fabric 1.21.11 с Loader 0.18.2 поместите в mods файл `moderntone-fabric-1.21.11-SNAPSHOT.jar` из scripts/loom/build/libs. Скрипт PowerShell также копирует его в dist. Варианты dev и dev-shadow предназначены для разработки. Уберите из профиля другие сборки Baritone с тем же идентификатором baritone-meteor. Сохраните копию baritone/settings.txt перед проверкой старого профиля.

[Команды Baritone](USAGE.md) · [Возможности](FEATURES.md) · [Документация исходного проекта](README.md)

## Управление

Вводите команды по одной в чат. Если сохранились настройки старого профиля, примените этот набор для первого запуска.

```text
#set freeLook false
#set smoothLook true
#set smoothLookTicks 5
#set smoothTurnLimit 24
#set randomLooking 0
#set randomLooking113 0
#set routeVariation 0.035
#set routeTurnCost 0.45
```

| Параметр | Как подобрать |
| --- | --- |
| smoothLookTicks | От 2 до 20. Начните с 5. Значение 8 даёт более плавный, долгий разворот. Это время отклика, полная остановка занимает дольше. |
| smoothTurnLimit | От 1 до 90 градусов за тик по каждой оси. Значение 16 замедлит широкие повороты. При малых значениях добыча и установка блоков могут замедлиться. |
| routeVariation | От 0 до 0.1. При 0.035 цена перехода увеличивается максимум на 3,5 процента. У каждой точки свой стабильный вес в рамках одного поиска. |
| routeTurnCost | От 0 до 2 тиков за поворот на 90°. Разворот стоит вдвое больше. Уменьшите значение для более извилистых маршрутов. |

Для сравнения с исходным поведением задайте smoothLook false, freeLook true, randomLooking 0.01, randomLooking113 2 и оба параметра route равными 0. Начните маршрут заново, чтобы пересчитать веса. Команда `#cancel` останавливает задачу.

## Как проверить в одиночном мире

1. Встаньте спиной к цели на ровной площадке. Запустите `#goto X Y Z`, подставив координаты цели. Повторите при 30 и 120 FPS. Скорость разворота должна зависеть от игровых тиков, а между кадрами камера должна плавно смещаться.
2. Пройдите через направление ±180° по F3. При малой смене направления камера должна пересечь границу по короткой дуге.
3. Проверьте `#mine 3 coal_ore` на открытой жиле, затем на жиле за препятствием. Следите, чтобы при развороте не повреждались соседние блоки. Остановите задачу посреди поворота и проверьте ручное управление.
4. На симметричной развилке повторите поиск из одной точки десять раз. Сравните стороны обхода и время пути при routeVariation 0 и 0.035. Узкий коридор с одним проходом не обязан меняться.

## Карта кода

- [SmoothTurn](src/main/java/baritone/behavior/SmoothTurn.java) рассчитывает скорость по двум осям и тормозит при приближении к цели. [LookBehavior](src/main/java/baritone/behavior/LookBehavior.java) выполняет шаг один раз за тик и сбрасывает скорость при потере цели.
- [MixinClientPlayerEntity](src/launch/java/baritone/launch/mixins/MixinClientPlayerEntity.java) интерполирует поворот между тиками кубической кривой Эрмита с ограничением касательных. При движении физика Baritone продолжает ориентироваться на направление пути. Во время быстрого поворота направление движения может опережать камеру. Для элитр и транспорта используется отдельная логика исходного проекта.
- [RoutePreference](src/main/java/baritone/pathing/calc/RoutePreference.java) меняет оценки допустимых переходов в [A*](src/main/java/baritone/pathing/calc/AStarPathFinder.java). Поворот оценивается по предыдущей точке лучшего найденного пути. Это эвристика, гарантий кратчайшего пути нет.
- [Settings](src/api/java/baritone/api/Settings.java) хранит начальные значения. Для настроек сборки см. [gradle.properties](gradle.properties).
