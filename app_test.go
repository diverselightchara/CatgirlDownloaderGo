// SPDX-License-Identifier: GPL-3.0-or-later
package main

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"image"
	"image/color"
	"image/png"
	"io"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

type mockTransport func(*http.Request) (*http.Response, error)

func (f mockTransport) RoundTrip(r *http.Request) (*http.Response, error) { return f(r) }
func reply(s string) *http.Response {
	return &http.Response{StatusCode: 200, Body: io.NopCloser(strings.NewReader(s)), Header: make(http.Header)}
}
func testApp(t *testing.T) *App {
	t.Helper()
	ctx, cancel := context.WithCancel(context.Background())
	t.Cleanup(cancel)
	return &App{prefs: defaults(), path: filepath.Join(t.TempDir(), "config.json"), fetchCtx: ctx, cancel: cancel}
}
func TestDefaultsAndPreferences(t *testing.T) {
	a := testApp(t)
	p := a.GetPreferences()
	if p.Mode != "Block NSFW" || p.Source != "catgirl" || p.Auto || p.Interval != 5 {
		t.Fatal(p)
	}
	p.Interval = 0
	p.Tags = "CAT_EARS solo"
	p, e := a.SetPreferences(p)
	if e != nil {
		t.Fatal(e)
	}
	if p.Interval != 1 || p.Tags != "cat_ears solo" {
		t.Fatal(p)
	}
	b, e := os.ReadFile(a.path)
	if e != nil || !json.Valid(b) {
		t.Fatal(e)
	}
	p.Source = "invalid"
	if _, e = a.SetPreferences(p); e == nil {
		t.Fatal("invalid source accepted")
	}
}
func TestURLSecurity(t *testing.T) {
	for _, u := range []string{"http://example.com/a", "file:///etc/passwd", "https://user:pass@example.com", "https://example.com:8080/a", "javascript:alert(1)"} {
		if safeURL(u) == nil {
			t.Fatal(u)
		}
	}
	if safeURL("https://example.com/art.png") != nil {
		t.Fatal("HTTPS rejected")
	}
	for _, s := range []string{"127.0.0.1", "10.0.0.1", "192.168.1.2", "169.254.169.254", "::1", "fc00::1"} {
		if publicIP(net.ParseIP(s)) {
			t.Fatal(s)
		}
	}
}
func TestSourceQueries(t *testing.T) {
	for _, source := range []string{"catgirl", "waifu", "danbooru"} {
		for _, mode := range []string{"Block NSFW", "Show everything", "Only NSFW"} {
			t.Run(source+mode, func(t *testing.T) {
				a := testApp(t)
				a.client = &http.Client{Transport: mockTransport(func(r *http.Request) (*http.Response, error) {
					q := r.URL.Query()
					switch source {
					case "catgirl":
						expected := map[string]string{"Block NSFW": "false", "Only NSFW": "true"}[mode]
						if q.Get("nsfw") != expected {
							t.Fatal(q)
						}
						return reply(fmt.Sprintf(`{"images":[{"id":"safe123","artist":"Example","nsfw":%t,"tags":[]}]}`, mode == "Only NSFW")), nil
					case "waifu":
						expected := map[string]string{"Block NSFW": "False", "Only NSFW": "True", "Show everything": "All"}[mode]
						if q.Get("IsNsfw") != expected {
							t.Fatal(q)
						}
						return reply(fmt.Sprintf(`{"items":[{"id":42,"url":"https://cdn.waifu.im/safe.png","isNsfw":%t,"tags":[],"artists":[{"name":"Example"}],"source":"https://example.com/post"}]}`, mode == "Only NSFW")), nil
					default:
						if q.Get("limit") != "1" || q.Get("random") != "true" || r.Header.Get("User-Agent") != userAgent {
							t.Fatal(q)
						}
						if mode == "Block NSFW" && !strings.Contains(q.Get("tags"), "rating:general") {
							t.Fatal(q)
						}
						rating := "g"
						if mode == "Only NSFW" {
							rating = "e"
						}
						return reply(fmt.Sprintf(`[{"id":42,"file_url":"https://cdn.donmai.us/safe.png","tag_string":"cat_ears","tag_string_artist":"Example other","rating":"%s"}]`, rating)), nil
					}
				})}
				p := defaults()
				p.Source = source
				p.Mode = mode
				pic, u, e := a.metadata(context.Background(), p)
				if e != nil || u == "" || pic.Artist != "Example" {
					t.Fatal(pic, u, e)
				}
			})
		}
	}
}
func TestForbiddenRetry(t *testing.T) {
	a := testApp(t)
	calls := 0
	a.client = &http.Client{Transport: mockTransport(func(r *http.Request) (*http.Response, error) {
		calls++
		return reply(`[{"id":42,"file_url":"https://example.com/safe.png","tag_string":"loli","rating":"g"}]`), nil
	})}
	p := defaults()
	p.Source = "danbooru"
	_, _, e := a.metadata(context.Background(), p)
	if e == nil || calls != 5 {
		t.Fatal(calls, e)
	}
}
func TestReloadAndPreserveOnFailure(t *testing.T) {
	a := testApp(t)
	img := image.NewRGBA(image.Rect(0, 0, 4, 3))
	img.Set(1, 1, color.RGBA{255, 0, 0, 255})
	var buf bytes.Buffer
	png.Encode(&buf, img)
	a.client = &http.Client{Transport: mockTransport(func(r *http.Request) (*http.Response, error) {
		if strings.Contains(r.URL.Path, "/api/") {
			return reply(`{"images":[{"id":"safe","artist":"Example","nsfw":false,"tags":[]}]}`), nil
		}
		return &http.Response{StatusCode: 200, Body: io.NopCloser(bytes.NewReader(buf.Bytes()))}, nil
	})}
	p, e := a.Reload()
	if e != nil || p.Width != 4 || p.Height != 3 || p.Filename != "nekos.moe_safe.png" || !strings.HasPrefix(p.Data, "data:image/png;base64,") {
		t.Fatal(p, e)
	}
	a.client = &http.Client{Transport: mockTransport(func(r *http.Request) (*http.Response, error) { return reply("not JSON"), nil })}
	if _, e = a.Reload(); e == nil {
		t.Fatal("accepted bad JSON")
	}
	if !bytes.Equal(a.raw, buf.Bytes()) {
		t.Fatal("lost saved bytes")
	}
	a.busy = true
	if _, e = a.Reload(); e == nil {
		t.Fatal("overlapping load")
	}
}
func TestResponseLimitsAndErrors(t *testing.T) {
	a := testApp(t)
	a.client = &http.Client{Transport: mockTransport(func(r *http.Request) (*http.Response, error) { return reply("12345"), nil })}
	if _, e := a.get(context.Background(), "https://nekos.moe", 4); e == nil {
		t.Fatal("limit not enforced")
	}
	a.client = &http.Client{Transport: mockTransport(func(r *http.Request) (*http.Response, error) { v := reply(""); v.StatusCode = 429; return v, nil })}
	if _, e := a.get(context.Background(), "https://nekos.moe", 4); e == nil {
		t.Fatal("HTTP error ignored")
	}
	u, _ := url.Parse("https://example.com")
	if secureClient().CheckRedirect(&http.Request{URL: u}, make([]*http.Request, 5)) == nil {
		t.Fatal("redirect limit")
	}
}
