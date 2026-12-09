# Developer shortcuts. Run `make help`.
PY ?= python3
VENV ?= .venv
BIN := $(VENV)/bin

.DEFAULT_GOAL := help
.PHONY: help install test lint audit ui ui-install screenshots assets check dev clean android android-test android-ui-test android-release

help: ## Show this help
	@grep -E '^[a-z-]+:.*## ' $(MAKEFILE_LIST) | awk -F':.*## ' '{printf "  \033[1m%-12s\033[0m %s\n", $$1, $$2}'

install: ## Create .venv and install backend + dev dependencies
	$(PY) -m venv $(VENV)
	$(BIN)/pip install -q -r backend/requirements-dev.txt

test: ## Run the backend test suite
	$(BIN)/python -m pytest -q

lint: ## Ruff lint
	$(BIN)/ruff check backend

audit: ## Static security scan and dependency vulnerability check
	$(BIN)/bandit -q -r backend/app -ll
	$(BIN)/pip-audit -r backend/requirements.txt

ui-install: ## Install the browser test tooling (jsdom, Playwright + Chromium)
	cd ui-tests && npm install && npx playwright install chromium

ui: ## Run the jsdom smoke test and the real-browser layout checks
	cd ui-tests && npm run smoke && npm run layout

screenshots: ## Regenerate README screenshots and graphics from demo data
	cd ui-tests && npm run screenshots
	node scripts/build-showcase.js
	$(PY) scripts/build_readme_assets.py

check: lint test audit ## Everything CI runs on the backend

android: ## Build the Android debug APK (android/app/build/outputs/apk/debug)
	cd android && ./gradlew :app:assembleDebug

android-test: ## Run the Android unit tests
	cd android && ./gradlew :app:testDebugUnitTest

android-ui-test: ## Run the Android UI tests on a connected device or emulator (the demo flow)
	cd android && ./gradlew :app:connectedDebugAndroidTest

android-release: ## Build the signed release APK (needs ~/.mixledger-signing, see android/README.md)
	cd android && ./gradlew :app:assembleRelease

dev: ## Run the app locally on http://localhost:8000 (needs MIXLEDGER_* env, see .env.example)
	cd backend && ../$(BIN)/uvicorn app.main:create_app --factory --reload

clean: ## Remove caches and build output
	find . -name __pycache__ -type d -prune -exec rm -rf {} +
	rm -rf .pytest_cache .ruff_cache .ui-shots
