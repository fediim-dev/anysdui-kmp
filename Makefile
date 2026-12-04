# AnySDUI-KMP Makefile
# ==============================================================================
# Self-documenting Makefile for AnySDUI Kotlin Multiplatform project.
# Run `make` or `make help` to see all available commands.

SHELL := /bin/bash
.DEFAULT_GOAL := help

# Auto-detect JAVA_HOME if not already configured in environment
ifndef JAVA_HOME
  ifneq ($(wildcard /Applications/Android\ Studio.app/Contents/jbr/Contents/Home),)
    export JAVA_HOME := /Applications/Android Studio.app/Contents/jbr/Contents/Home
  else ifneq ($(wildcard /Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home),)
    export JAVA_HOME := /Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home
  endif
endif

# Colors for terminal output
BOLD   := $(shell tput bold 2>/dev/null || echo '')
RESET  := $(shell tput sgr0 2>/dev/null || echo '')
GREEN  := $(shell tput setaf 2 2>/dev/null || echo '')
CYAN   := $(shell tput setaf 6 2>/dev/null || echo '')
YELLOW := $(shell tput setaf 3 2>/dev/null || echo '')

# Gradle Wrapper Executable
GRADLEW := ./gradlew

# ------------------------------------------------------------------------------
# Help & Discovery
# ------------------------------------------------------------------------------

.PHONY: help
help: ## Display this help message with all targets
	@printf "\n$(BOLD)AnySDUI-KMP Build & Run Commands$(RESET)\n"
	@printf "$(CYAN)Usage:$(RESET) make [target]\n\n"
	@awk 'BEGIN {FS = ":.*##"; category=""} \
		/^##@/ { category = substr($$0, 5); printf "\n$(BOLD)%s$(RESET)\n", category; next } \
		/^[a-zA-Z_-]+:.*?##/ { \
			printf "  $(GREEN)%-24s$(RESET) %s\n", $$1, $$2 \
		}' $(MAKEFILE_LIST)
	@printf "\n"

##@ Building & Packaging

.PHONY: build
build: ## Assemble all modules and platform targets
	@echo "$(BOLD)$(GREEN)Assembling all modules...$(RESET)"
	$(GRADLEW) assemble

##@ Publishing

# Only a value of [0-9A-Za-z.+-] is read; anything else leaves it empty, so publish-release's version check fails.
VERSION_NAME := $(shell sed -n 's/^VERSION_NAME=\([0-9A-Za-z.+-]*\)$$/\1/p' gradle.properties)

.PHONY: publish-local
publish-local: ## Publish every library to mavenLocal (~/.m2) at VERSION_NAME
	@echo "$(BOLD)$(GREEN)Publishing $(VERSION_NAME) to mavenLocal...$(RESET)"
	$(GRADLEW) publishToMavenLocal

.PHONY: publish-release
publish-release: ## Tag v<VERSION_NAME> on clean, up-to-date main and push it; publish-release.yml publishes to Maven Central
	@tools/verify-publication.sh --check-release "v$(VERSION_NAME)"
	@test "$$(git rev-parse --abbrev-ref HEAD)" = main || { echo "FAIL: release from main, not $$(git rev-parse --abbrev-ref HEAD)" >&2; exit 1; }
	@test -z "$$(git status --porcelain)" || { echo "FAIL: working tree is not clean" >&2; exit 1; }
	@git fetch -q origin main || { echo "FAIL: could not fetch origin/main" >&2; exit 1; }
	@test "$$(git rev-parse HEAD)" = "$$(git rev-parse origin/main)" || { echo "FAIL: local main differs from origin/main" >&2; exit 1; }
	git tag "v$(VERSION_NAME)"
	git push origin "v$(VERSION_NAME)"

##@ Testing & Verification

.PHONY: test
test: ## Run all multiplatform unit tests across all modules
	@echo "$(BOLD)$(GREEN)Running all tests...$(RESET)"
	$(GRADLEW) test

.PHONY: abi-check
abi-check: ## Check published-module ABI dump coverage and run KGP checkKotlinAbi
	@echo "$(BOLD)$(GREEN)Running ABI validation checks...$(RESET)"
	tools/verify-publication.sh --check-abi-dumps
	$(GRADLEW) checkKotlinAbi --console=plain

.PHONY: test-ci
test-ci: abi-check ## Run exact CI test suite (ABI checks, multi-module JVM tests, and browser test suites)
	@echo "$(BOLD)$(GREEN)Running CI test suite...$(RESET)"
	$(GRADLEW) :sample-designsystem:kspCommonMainKotlinMetadata :anysdui-protocol:jvmTest :anysdui-a2a:jvmTest :anysdui-agent:jvmTest :anysdui-agent-a2a:jvmTest :anysdui-runtime:jvmTest :anysdui-validation:jvmTest :anysdui-transport-ktor:jvmTest :anysdui-processor:test :anysdui-compose-material3:jvmTest :anysdui-compose-foundation:jvmTest :anysdui-compose-material:jvmTest :sample-designsystem:jvmTest :anysdui-compose-3d:jvmTest :anysdui-compose-charts:jvmTest :anysdui-compose-cupertino:jvmTest :anysdui-compose-markdown:jvmTest :anysdui-compose-basic:jvmTest :anysdui-compose-basic:jsBrowserTest :anysdui-compose-basic:wasmJsBrowserTest :anysdui-compose-mcp:jvmTest :anysdui-compose-mcp:jsBrowserTest :anysdui-compose-mcp:wasmJsBrowserTest :anysdui-compose-xr:jvmTest :anysdui-theme-import:test

.PHONY: test-conformance
test-conformance: ## Run A2UI protocol conformance validation suite
	@echo "$(BOLD)$(GREEN)Running A2UI conformance test suite...$(RESET)"
	$(GRADLEW) :anysdui-protocol:jvmTest --tests "dev.fediim.anysdui.protocol.A2uiConformanceTest"

.PHONY: test-a2ui-conformance
test-a2ui-conformance: ## Run upstream's A2UI v1.0 conformance cases against the runtime (known failures listed)
	@echo "$(BOLD)$(GREEN)Running upstream A2UI conformance suite...$(RESET)"
	$(GRADLEW) :anysdui-runtime:jvmTest --tests "*A2uiUpstreamConformanceTest*"

.PHONY: verify
verify: test-ci test-conformance test-a2ui-conformance ## Run the pre-PR verification (test-ci and both conformance suites)
	@echo "$(BOLD)$(GREEN)make verify passed (it does not run lint-android, catalog-skills-check or docs-check).$(RESET)"

.PHONY: test-protocol
test-protocol: ## Run protocol module tests
	@echo "$(BOLD)$(GREEN)Testing anysdui-protocol...$(RESET)"
	$(GRADLEW) :anysdui-protocol:jvmTest

.PHONY: test-processor
test-processor: ## Run KSP compiler processor tests
	@echo "$(BOLD)$(GREEN)Testing anysdui-processor...$(RESET)"
	$(GRADLEW) :anysdui-processor:test

.PHONY: test-runtime
test-runtime: ## Run runtime engine tests
	@echo "$(BOLD)$(GREEN)Testing anysdui-runtime...$(RESET)"
	$(GRADLEW) :anysdui-runtime:jvmTest

.PHONY: test-validation
test-validation: ## Run catalog model and validator tests
	@echo "$(BOLD)$(GREEN)Testing anysdui-validation...$(RESET)"
	$(GRADLEW) :anysdui-validation:jvmTest

.PHONY: lint-android
lint-android: ## Run Android lint on the Android target of the published modules (errors fail, warnings print)
	@echo "$(BOLD)$(GREEN)Running Android lint...$(RESET)"
	$(GRADLEW) :anysdui-runtime:lintAndroidMain :anysdui-validation:lintAndroidMain :anysdui-a2a:lintAndroidMain :anysdui-compose-basic:lintAndroidMain :anysdui-compose-3d:lintAndroidMain :anysdui-compose-charts:lintAndroidMain :anysdui-compose-cupertino:lintAndroidMain :anysdui-compose-markdown:lintAndroidMain :anysdui-compose-mcp:lintAndroidMain :anysdui-protocol:lintAndroidMain :anysdui-annotations:lintAndroidMain :anysdui-agent:lintAndroidMain :anysdui-transport-ktor:lintAndroidMain :anysdui-compose-foundation:lintAndroidMain :anysdui-compose-material:lintAndroidMain :anysdui-compose-material3:lintAndroidMain :anysdui-compose-testing:lintAndroidMain :anysdui-compose-media:lintAndroidMain :anysdui-compose-xr:lintAndroidMain

##@ Code Generation & KSP

.PHONY: ksp
# <module>:<slug> of every catalog module; must match the lists in CatalogTest and CatalogBundleTest.
CATALOG_MODULES = sample-designsystem:sample-designsystem anysdui-compose-material:compose-material \
	anysdui-compose-material3:compose-material3 anysdui-compose-foundation:compose-foundation \
	anysdui-compose-3d:compose-3d anysdui-compose-charts:compose-charts \
	anysdui-compose-cupertino:compose-cupertino anysdui-compose-markdown:compose-markdown \
	anysdui-compose-basic:compose-basic \
	anysdui-compose-mcp:compose-mcp anysdui-compose-xr:compose-xr

ksp: ## Run KSP code generators and component catalog emission; vendors catalog.bundle.json and the generation profile
	@echo "$(BOLD)$(GREEN)Running KSP processing & catalog generation...$(RESET)"
	$(GRADLEW) kspCommonMainKotlinMetadata
	@for pair in $(CATALOG_MODULES); do \
		module=$${pair%%:*}; slug=$${pair##*:}; \
		bundle=$$module/build/generated/ksp/metadata/commonMain/resources/catalog.bundle.json; \
		cp $$bundle contract/catalogs/$$slug-catalog.bundle.json || exit 1; \
		cp $$module/build/generated/ksp/metadata/commonMain/resources/$$slug.generation-profile.json contract/catalogs/$$slug.generation-profile.json || exit 1; \
	done

CATALOG_SKILLS = uv run --project tools/catalog-skills --frozen python tools/catalog-skills/generate.py
# --locked also fails when uv.lock no longer matches tools/catalog-skills/pyproject.toml.
CATALOG_SKILLS_CHECK = uv run --project tools/catalog-skills --locked python tools/catalog-skills/generate.py
PROMPT_SIZE_CHECK = uv run --project tools/catalog-skills --locked python tools/prompt-size/check.py

.PHONY: catalog-skills
catalog-skills: ## Regenerate agent skills (contract/skills) from the catalogs (needs uv 0.9.13)
	@echo "$(BOLD)$(GREEN)Generating agent skills from contract/catalogs...$(RESET)"
	$(CATALOG_SKILLS) --out contract/skills

.PHONY: catalog-smoke
catalog-smoke: ## Dev-time smoke test: upstream's agent SDK loads every vendored catalog with its extension definitions inlined, and the M3 bundle (needs uv 0.9.13)
	@echo "$(BOLD)$(GREEN)Loading contract/catalogs with the upstream agent SDK...$(RESET)"
	uv run --project tools/catalog-skills --frozen python -m unittest discover -s tools/catalog-skills -p 'test_catalog*.py' -v

.PHONY: catalog-skills-check
catalog-skills-check: ## Fail when committed agent skills differ from freshly generated ones
	@tmp=$$(mktemp -d); trap 'rm -rf "$$tmp"' EXIT; \
	  $(CATALOG_SKILLS_CHECK) --out $$tmp >/dev/null || exit 1; \
	  diff -r $$tmp contract/skills || { echo "contract/skills is stale: run 'make catalog-skills' and commit the result"; exit 1; }

.PHONY: prompt-size-check
prompt-size-check: ## Check the generation-profile prompts of the basic and Material 3 catalogs against the budget in tools/prompt-size/budget.txt (needs uv 0.9.13)
	@echo "$(BOLD)$(GREEN)Checking prompt sizes against the budget in tools/prompt-size/budget.txt...$(RESET)"
	$(PROMPT_SIZE_CHECK) --self-test
	$(PROMPT_SIZE_CHECK)

WORKFLOWS ?= .github/workflows

.PHONY: workflow-check
workflow-check: ## Fail when a hand-written workflow has a tag-pinned action, no permissions:, or a checkout without persist-credentials: false
	@fail=0; \
	for f in $(WORKFLOWS)/*.yml; do \
	  [ -f "$$f" ] || continue; \
	  if grep -E 'uses:' "$$f" | grep -vqE 'uses:[[:space:]]*[^[:space:]#]+@[0-9a-f]{40}([[:space:]]|$$)'; then \
	    echo "$$f: a uses: line is not pinned to a 40-character commit SHA"; fail=1; fi; \
	  grep -qE '^[[:space:]]*permissions:' "$$f" || { echo "$$f: no permissions: block"; fail=1; }; \
	  if grep -qE '^[[:space:]]*permissions:[[:space:]]*["'"'"']?write-all' "$$f"; then echo "$$f: permissions: write-all"; fail=1; fi; \
	  checkouts=$$(grep -c 'actions/checkout@' "$$f"); persists=$$(grep -c 'persist-credentials: false' "$$f"); \
	  if [ "$$checkouts" -gt "$$persists" ]; then \
	    echo "$$f: $$checkouts checkout step(s) but $$persists persist-credentials: false"; fail=1; fi; \
	done; \
	[ "$$fail" -eq 0 ] || exit 1; \
	echo "workflow-check passed"

.PHONY: python-locks
python-locks: ## Regenerate the hash-locked Python installs: tools/docs-check/requirements.txt (MkDocs) and tools/catalog-skills/uv-requirements.txt (uv 0.9.13; needs uv 0.9.13; #384)
	@root=$$(pwd); tmp=$$(mktemp -d); trap 'rm -rf "$$tmp"' EXIT; \
	  printf '%s\n' 'mkdocs>=1.6,<2' 'mkdocs-material>=9.7,<10' > "$$tmp/docs.in"; \
	  printf '%s\n' 'uv==0.9.13' > "$$tmp/uv.in"; \
	  cd "$$tmp" || exit 1; \
	  uv pip compile docs.in --universal --python-version 3.12 --generate-hashes --custom-compile-command 'make python-locks' -o "$$root/tools/docs-check/requirements.txt" || exit 1; \
	  uv pip compile uv.in --universal --python-version 3.12 --generate-hashes --custom-compile-command 'make python-locks' -o "$$root/tools/catalog-skills/uv-requirements.txt"

##@ Documentation

.PHONY: docs-serve
docs-serve: ## Serve MkDocs documentation locally at http://localhost:8000
	@echo "$(BOLD)$(GREEN)Starting MkDocs...$(RESET)"
	mkdocs serve

.PHONY: docs-build
docs-build: ## Build static MkDocs documentation site to /site
	@echo "$(BOLD)$(GREEN)Building MkDocs static site...$(RESET)"
	mkdocs build

.PHONY: docs-install
docs-install: ## Install the hash-locked Python dependencies for documentation (tools/docs-check/requirements.txt; make python-locks regenerates it)
	@echo "$(BOLD)$(GREEN)Installing mkdocs and mkdocs-material...$(RESET)"
	pip install --require-hashes --only-binary :all: -r tools/docs-check/requirements.txt

.PHONY: docs-tooling-install
docs-tooling-install: ## Install the locked Node tooling and Playwright Chromium that docs-check uses
	npm ci --ignore-scripts --prefix tools/docs-check
	tools/docs-check/node_modules/.bin/playwright install chromium

.PHONY: docs-check
docs-check: ## Build the docs in strict mode and parse every Mermaid diagram (run docs-tooling-install once)
	@echo "$(BOLD)$(GREEN)Checking documentation...$(RESET)"
	mkdocs build --strict
	node tools/check-mermaid.mjs --self-test
	node tools/check-mermaid.mjs

##@ Environment & Maintenance

.PHONY: setup
setup: ## Prepare environment and ensure gradlew executable permissions
	@chmod +x gradlew
	@echo "$(BOLD)$(GREEN)Environment setup completed.$(RESET)"

.PHONY: doctor
doctor: ## Check toolchain dependencies (JDK, Node, Python, MkDocs, Xcode, Android)
	@echo "$(BOLD)Checking toolchain prerequisites:$(RESET)"
	@printf "  - Java: " && ("$${JAVA_HOME:-java}"/bin/java -version 2>&1 | head -n 1 || java -version 2>&1 | head -n 1 || echo "$(YELLOW)Not found$(RESET)")
	@printf "  - JAVA_HOME: " && echo "$${JAVA_HOME:-Not configured in environment (using default PATH)}"
	@printf "  - Node: " && (node -v 2>&1 || echo "$(YELLOW)Not found$(RESET)")
	@printf "  - Python: " && (python3 --version 2>&1 || echo "$(YELLOW)Not found$(RESET)")
	@printf "  - MkDocs: " && (mkdocs --version 2>&1 || echo "$(YELLOW)Not found (run 'make docs-install')$(RESET)")
	@printf "  - Xcode (macOS): " && (xcode-select -p 2>&1 || echo "$(YELLOW)Not found$(RESET)")
	@printf "  - Android SDK: " && echo "$${ANDROID_HOME:-$${ANDROID_SDK_ROOT:-Not set}}"

.PHONY: clean
clean: ## Clean build outputs across all Gradle modules
	@echo "$(BOLD)$(GREEN)Cleaning Gradle build outputs...$(RESET)"
	$(GRADLEW) clean

.PHONY: clean-all
clean-all: clean ## Clean Gradle outputs, .gradle cache, build dirs, and generated site
	@echo "$(BOLD)$(GREEN)Cleaning caches and temporary artifacts...$(RESET)"
	rm -rf .gradle build site
	find . -type d -name "build" -prune -exec rm -rf {} +
	@echo "$(BOLD)$(GREEN)Deep clean complete.$(RESET)"
