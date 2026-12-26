default:
    @just --list

check:
    ./gradlew check

test:
    ./gradlew test

spotless:
    ./gradlew spotlessApply

ui:
    ./gradlew run

cli game demo:
    ./gradlew run --args="--game {{quote(game)}} --demo {{quote(demo)}}"

clean:
    ./gradlew clean
