// Mocha's default of 2 s per test fails a test that only waited for a busy host (ChildSlotTest, #1067).
// The Kotlin Gradle plugin appends every file of this directory to the Karma config of both browser test tasks.
config.set({ client: { mocha: { timeout: 30000 } } });
