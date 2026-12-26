plugins {
    id("triplea-published-library")
}

// The servers that use this library run on Java 21.
tasks.compileJava {
    options.release = 21
}
