plugins {
    id("triplea-published-library")
}

// lobby-server runs on Java 21.
tasks.compileJava {
    options.release = 21
}
