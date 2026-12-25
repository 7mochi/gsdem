default:
    @just --list

check:
    ./gradlew check

test:
    ./gradlew test

spotless:
    ./gradlew spotlessApply

run game demo:
    ./gradlew :cli:run --args="--game {{quote(game)}} --demo {{quote(demo)}}"

cli:
    ./gradlew :cli:run

clean:
    ./gradlew clean
