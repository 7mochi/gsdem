default:
    @just --list

check:
    ./gradlew check

test:
    ./gradlew test

spotless:
    ./gradlew spotlessApply

run game demo:
    ./gradlew run --args="--game {{quote(game)}} --demo {{quote(demo)}}"

cli:
    ./gradlew run

clean:
    ./gradlew clean
