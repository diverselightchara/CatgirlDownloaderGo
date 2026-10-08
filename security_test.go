// SPDX-License-Identifier: GPL-3.0-or-later
package main

import (
	"context"
	"net/http"
	"net/url"
	"strings"
	"testing"
)

func TestRejectTagBypasses(t *testing.T) {
	for _, tags := range []string{"{solo}", "solo {rating:e}", "solo OR 1girl", "rating:explicit", "-rating:general", "~rating:e", "~solo", "solo OR rating:e", "solo | nude", "(solo)", "lo_li", "-shota", "LOLICON", "loli*", "loli%20", "raTING:g", "solo\nOR\n1girl", "-rating:*", "source:https://evil.test", "solo,shota", "\\loli"} {
		if _, e := parseTags(tags); e == nil {
			t.Fatalf("accepted %q", tags)
		}
	}
	for _, tags := range []string{"cat_ears solo", "-male 1girl", "", "long_hair"} {
		if _, e := parseTags(tags); e != nil {
			t.Fatalf("rejected %q", tags)
		}
	}
}
func TestMetadataFailClosedBeforeImageFetch(t *testing.T) {
	cases := []struct{ source, body string }{
		{"catgirl", `{"images":[{"id":"a","tags":[]}]}`},
		{"catgirl", `{"images":[{"id":"a","nsfw":false}]}`},
		{"catgirl", `{"images":[{"id":"a","nsfw":true,"tags":[]}]}`},
		{"catgirl", `{"images":[{"id":"a","nsfw":false,"tags":["LO_LI"]}]}`},
		{"waifu", `{"items":[{"id":1,"url":"https://cdn.waifu.im/a.png","tags":[]}]}`},
		{"waifu", `{"items":[{"id":1,"url":"https://cdn.waifu.im/a.png","isNsfw":false}]}`},
		{"waifu", `{"items":[{"id":1,"url":"https://cdn.waifu.im/a.png","isNsfw":true,"tags":[]}]}`},
		{"waifu", `{"items":[{"id":1,"url":"https://cdn.waifu.im/a.png","isNsfw":false,"tags":[{"name":"Shota"}]}]}`},
		{"waifu", `{"items":[{"id":1,"url":"https://cdn.waifu.im/a.png","isNsfw":false,"tags":[{"id":1}]}]}`},
		{"danbooru", `[{"id":1,"file_url":"https://cdn.donmai.us/a.png","rating":"e","tag_string":"solo"}]`},
		{"danbooru", `[{"id":1,"file_url":"https://cdn.donmai.us/a.png","rating":"g","tag_string":"shota"}]`},
		{"danbooru", `[{"id":1,"file_url":"https://cdn.donmai.us/a.png","tag_string":"solo"}]`},
		{"danbooru", `[{"id":1,"file_url":"https://cdn.donmai.us/a.png","rating":"g"}]`},
	}
	for _, c := range cases {
		t.Run(c.source+c.body, func(t *testing.T) {
			a := testApp(t)
			a.prefs.Source = c.source
			imageRequests := 0
			a.client = &http.Client{Transport: mockTransport(func(r *http.Request) (*http.Response, error) {
				if !(strings.Contains(r.URL.Path, "/api/") || r.URL.Path == "/images" || r.URL.Path == "/posts.json") {
					imageRequests++
				}
				return reply(c.body), nil
			})}
			if _, e := a.Reload(); e == nil {
				t.Fatal("invalid metadata accepted")
			}
			if imageRequests != 0 || len(a.raw) != 0 {
				t.Fatal("image fetched or displayed")
			}
		})
	}
}
func TestFetchHostAndRedirectPolicy(t *testing.T) {
	for _, s := range []string{"https://127.0.0.1/a", "https://example.com/a", "https://cdn.waifu.im.evil.test/a", "https://cdn.waifu.im./a", "http://cdn.waifu.im/a", "https://cdn.waifu.im:8080/a", "https://user@cdn.waifu.im/a"} {
		if fetchURL(s) == nil {
			t.Fatal(s)
		}
		u, e := url.Parse(s)
		if e == nil && secureClient().CheckRedirect(&http.Request{URL: u}, nil) == nil {
			t.Fatal("redirect accepted", s)
		}
	}
	for _, s := range []string{"https://nekos.moe/a", "https://api.waifu.im/images", "https://cdn.waifu.im/a", "https://cdn.donmai.us/a"} {
		if e := fetchURL(s); e != nil {
			t.Fatal(e)
		}
	}
}
func TestDanbooruIndependentRatingAllModes(t *testing.T) {
	for _, mode := range []string{"Block NSFW", "Only NSFW", "Show everything"} {
		for _, rating := range []string{"g", "q", "s", "e", "", "unknown"} {
			a := testApp(t)
			p := defaults()
			p.Source = "danbooru"
			p.Mode = mode
			a.client = &http.Client{Transport: mockTransport(func(r *http.Request) (*http.Response, error) {
				return reply(`[{"id":1,"file_url":"https://cdn.donmai.us/a.png","tag_string":"solo","rating":"` + rating + `"}]`), nil
			})}
			_, _, e := a.metadata(context.Background(), p)
			want := len(rating) == 1 && strings.Contains("gqse", rating) && (mode == "Show everything" || (mode == "Block NSFW" && rating == "g") || (mode == "Only NSFW" && rating == "e"))
			if (e == nil) != want {
				t.Fatalf("%s %q error=%v", mode, rating, e)
			}
		}
	}
}

func TestBooleanMetadataAllModes(t *testing.T) {
	for _, source := range []string{"catgirl", "waifu"} {
		for _, mode := range []string{"Block NSFW", "Only NSFW", "Show everything"} {
			for _, value := range []string{"missing", "null", "false", "true"} {
				t.Run(source+mode+value, func(t *testing.T) {
					field := "nsfw"
					if source == "waifu" {
						field = "isNsfw"
					}
					flag := ""
					if value != "missing" {
						flag = ",\"" + field + "\":" + value
					}
					body := "{\"images\":[{\"id\":\"safe\",\"tags\":[]" + flag + "}]}"
					if source == "waifu" {
						body = "{\"items\":[{\"id\":1,\"url\":\"https://cdn.waifu.im/safe.png\",\"tags\":[]" + flag + "}]}"
					}
					a := testApp(t)
					a.client = &http.Client{Transport: mockTransport(func(r *http.Request) (*http.Response, error) { return reply(body), nil })}
					p := defaults()
					p.Source = source
					p.Mode = mode
					_, _, err := a.metadata(context.Background(), p)
					want := (value == "false" || value == "true") && (mode == "Show everything" || (mode == "Block NSFW" && value == "false") || (mode == "Only NSFW" && value == "true"))
					if (err == nil) != want {
						t.Fatalf("accepted=%v want=%v error=%v", err == nil, want, err)
					}
				})
			}
		}
	}
}
