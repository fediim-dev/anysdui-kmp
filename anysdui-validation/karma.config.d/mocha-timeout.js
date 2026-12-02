// ThemeSpecLogicTest.testManyFaultyComponentOverridesCostBoundedErrors (#862) validates 50,000
// component overrides with 10,000-character names; in ChromeHeadless it needs more than mocha's
// 2-second default per test. 20 seconds still fails a hang.
config.set({ client: { mocha: { timeout: 20000 } } });
