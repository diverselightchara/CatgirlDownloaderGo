TAGS = desktop,production,webkit2_41
.PHONY: build test vet ui
ui:
	npm ci
	npm run build:ui
build:
	mkdir -p dist
	go build -trimpath -tags '$(TAGS)' -ldflags '-s -w' -o dist/CatgirlDownloaderGo .
vet:
	go vet -tags '$(TAGS)' ./...
test:
	go test -race -cover -tags '$(TAGS)' ./...
