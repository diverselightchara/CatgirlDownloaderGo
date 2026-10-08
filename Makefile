GO_TAGS := desktop,production,webkit2_41
.PHONY: build test frontend
frontend:
	npm ci
	npx esbuild frontend/app.source.js --bundle --format=esm --target=es2020 --outfile=frontend/app.js
build:
	mkdir -p dist
	go build -tags "$(GO_TAGS)" -trimpath -ldflags "-s -w" -o dist/CatgirlDownloaderGo .
test:
	go test -race -tags webkit2_41 ./...
	go vet -tags webkit2_41 ./...
