// SPDX-License-Identifier: GPL-3.0-or-later
package main

import (
	"context"
	"embed"
	"github.com/wailsapp/wails/v2"
	"github.com/wailsapp/wails/v2/pkg/options"
	"github.com/wailsapp/wails/v2/pkg/options/assetserver"
	"log"
	"os"
)

//go:embed all:frontend
var assets embed.FS

func main() {
	a, err := newApp()
	if err != nil {
		log.Fatal(err)
	}
	err = wails.Run(&options.App{Title: "Catgirl Downloader Go", Width: 1120, Height: 790, MinWidth: 620, MinHeight: 540, AssetServer: &assetserver.Options{Assets: assets}, OnStartup: func(ctx context.Context) { a.ctx = ctx }, OnShutdown: func(ctx context.Context) { a.cancel() }, Bind: []interface{}{a}})
	if err != nil {
		log.Print(err)
		os.Exit(1)
	}
}
