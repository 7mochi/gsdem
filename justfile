default:
    @just --list

check:
    ./gradlew check

test:
    ./gradlew test

spotless:
    ./gradlew spotlessApply

run:
    ./gradlew :ui:run

cli:
    ./gradlew :cli:run

clean:
    ./gradlew clean
