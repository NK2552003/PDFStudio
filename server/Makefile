.PHONY: help token build up down logs test lint load-test

help:
	@echo "Targets: token | build | up | down | logs | lint | test | load-test"

token:
	@python3 -c "import secrets; print(secrets.token_hex(32))"

build:
	docker compose build

up:
	mkdir -p custom-fonts
	docker compose up -d

down:
	docker compose down

logs:
	docker compose logs -f converter

lint:
	ruff check app tests

test:
	python3 -m unittest discover -s tests -v

load-test:
	python3 tests/load_test.py
