## Summary

<!-- Briefly describe what this PR changes and why. -->

Closes #

## Verification

- [ ] `./gradlew check` passes locally
- [ ] `./gradlew checkKotlinAbi` passes (or `updateKotlinAbi` was run and ABI impact is explained below)
- [ ] `./gradlew kspCommonMainKotlinMetadata` re-run if `@SduiCatalog` / `@SduiComponent` declarations or schemas changed
- [ ] Documentation updated (`mkdocs build --strict` passes) if public behavior or guides changed
- [ ] New or updated tests cover the change

## Public API / ABI Impact

<!-- State whether public API changed (`none`, `additive`, or `breaking`) and explain any ABI dump changes. -->

## Contribution Licensing

By submitting this pull request, I confirm that my contribution is licensed under the **Apache License, Version 2.0** in accordance with [CONTRIBUTING.md](https://github.com/fediim-dev/anysdui-kmp/blob/main/CONTRIBUTING.md) (including Apache 2.0 Section 5 "Submission of Contributions").
