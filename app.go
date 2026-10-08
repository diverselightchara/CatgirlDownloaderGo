// SPDX-License-Identifier: GPL-3.0-or-later
package main

import (
	"bytes"
	"context"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"github.com/wailsapp/wails/v2/pkg/runtime"
	_ "golang.org/x/image/webp"
	"image"
	_ "image/gif"
	_ "image/jpeg"
	_ "image/png"
	"io"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"sync"
	"time"
)

const maxImage = 32 << 20
const userAgent = "CatgirlDownloaderGo/0.1 (+https://git.chararom.xyz/diverselightchara/CatgirlDownloaderGo)"

type Preferences struct {
	Source   string `json:"source"`
	Mode     string `json:"nsfw_mode"`
	Auto     bool   `json:"auto_reload_enabled"`
	Interval int    `json:"auto_reload_interval"`
	Tags     string `json:"danbooru_tags"`
}
type Picture struct {
	Data     string `json:"data"`
	Artist   string `json:"artist"`
	Link     string `json:"link"`
	Filename string `json:"filename"`
	Source   string `json:"source"`
	Width    int    `json:"width"`
	Height   int    `json:"height"`
}
type App struct {
	ctx      context.Context
	fetchCtx context.Context
	cancel   context.CancelFunc
	mu       sync.Mutex
	prefs    Preferences
	path     string
	client   *http.Client
	busy     bool
	raw      []byte
	picture  Picture
}

func defaults() Preferences { return Preferences{Source: "catgirl", Mode: "Block NSFW", Interval: 5} }

var simpleTag = regexp.MustCompile(`^-?[a-z0-9_]+$`)

func parseTags(tags string) (string, error) {
	out := []string{}
	for _, t := range strings.Fields(strings.ToLower(tags)) {
		// Deliberately support only conjunctions of literal tags. No metatags,
		// OR, wildcards, escapes, groups or aliases can weaken the rating gate.
		if !simpleTag.MatchString(t) || t == "or" || t == "and" || t == "not" || forbidden(t) {
			return "", errors.New("Use literal tags only; rating overrides, operators and moderated tags are rejected")
		}
		out = append(out, t)
	}
	return strings.Join(out, " "), nil
}
func cleanTags(tags string) string { out, _ := parseTags(tags); return out }
func validatePrefs(p Preferences) (Preferences, error) {
	if p.Source != "catgirl" && p.Source != "waifu" && p.Source != "danbooru" {
		return p, errors.New("Unknown image source")
	}
	if p.Mode != "Block NSFW" && p.Mode != "Only NSFW" && p.Mode != "Show everything" {
		return p, errors.New("Unknown content mode")
	}
	if len(p.Tags) > 2048 {
		return p, errors.New("Search tags are too long")
	}
	tags, err := parseTags(p.Tags)
	if err != nil {
		return p, err
	}
	p.Tags = tags
	if p.Interval < 1 {
		p.Interval = 1
	}
	if p.Interval > 3600 {
		p.Interval = 3600
	}
	return p, nil
}
func newApp() (*App, error) {
	dir, e := os.UserConfigDir()
	if e != nil {
		return nil, e
	}
	p := defaults()
	path := filepath.Join(dir, "catgirldownloadergo", "config.json")
	b, e := os.ReadFile(path)
	if os.IsNotExist(e) {
		b, _ = os.ReadFile(filepath.Join(dir, "catgirldownloaderqt", "config.json"))
	}
	if len(b) > 0 {
		if json.Unmarshal(b, &p) != nil {
			p = defaults()
		}
	}
	if v, e := validatePrefs(p); e == nil {
		p = v
	} else {
		p = defaults()
	}
	ctx, cancel := context.WithCancel(context.Background())
	return &App{prefs: p, path: path, fetchCtx: ctx, cancel: cancel, client: secureClient()}, nil
}
func (a *App) GetPreferences() Preferences { a.mu.Lock(); defer a.mu.Unlock(); return a.prefs }
func (a *App) SetPreferences(p Preferences) (Preferences, error) {
	p, e := validatePrefs(p)
	if e != nil {
		return p, e
	}
	a.mu.Lock()
	defer a.mu.Unlock()
	if e = os.MkdirAll(filepath.Dir(a.path), 0700); e != nil {
		return p, e
	}
	b, e := json.MarshalIndent(p, "", "  ")
	if e != nil {
		return p, e
	}
	f, e := os.CreateTemp(filepath.Dir(a.path), ".config-*")
	if e != nil {
		return p, e
	}
	defer os.Remove(f.Name())
	if _, e = f.Write(b); e != nil {
		f.Close()
		return p, e
	}
	if e = f.Close(); e != nil {
		return p, e
	}
	if e = os.Rename(f.Name(), a.path); e != nil {
		return p, e
	}
	a.prefs = p
	return p, nil
}
func safeURL(s string) error {
	u, e := url.Parse(s)
	if e != nil || u.Scheme != "https" || u.Hostname() == "" || u.User != nil || (u.Port() != "" && u.Port() != "443") {
		return errors.New("Source returned an unsafe URL; HTTPS is required")
	}
	return nil
}
func publicIP(ip net.IP) bool {
	return ip.IsGlobalUnicast() && !ip.IsPrivate() && !ip.IsLoopback() && !ip.IsLinkLocalUnicast() && !ip.Equal(net.ParseIP("169.254.169.254"))
}
func secureClient() *http.Client {
	tr := &http.Transport{TLSHandshakeTimeout: 10 * time.Second, ResponseHeaderTimeout: 10 * time.Second, MaxIdleConns: 8, IdleConnTimeout: 60 * time.Second}
	tr.DialContext = func(ctx context.Context, network, address string) (net.Conn, error) {
		host, port, e := net.SplitHostPort(address)
		if e != nil {
			return nil, e
		}
		ips, e := net.DefaultResolver.LookupIP(ctx, "ip", host)
		if e != nil {
			return nil, e
		}
		if len(ips) == 0 {
			return nil, errors.New("No address for host")
		}
		for _, ip := range ips {
			if !publicIP(ip) {
				return nil, errors.New("Private network image URLs are blocked")
			}
		}
		d := net.Dialer{Timeout: 10 * time.Second}
		return d.DialContext(ctx, network, net.JoinHostPort(ips[0].String(), port))
	}
	return &http.Client{Transport: tr, Timeout: 30 * time.Second, CheckRedirect: func(req *http.Request, via []*http.Request) error {
		if len(via) >= 5 {
			return errors.New("Too many redirects")
		}
		return fetchURL(req.URL.String())
	}}
}
func (a *App) get(ctx context.Context, s string, limit int64) ([]byte, error) {
	if e := fetchURL(s); e != nil {
		return nil, e
	}
	req, e := http.NewRequestWithContext(ctx, http.MethodGet, s, nil)
	if e != nil {
		return nil, e
	}
	req.Header.Set("User-Agent", userAgent)
	r, e := a.client.Do(req)
	if e != nil {
		return nil, e
	}
	defer r.Body.Close()
	if r.StatusCode != 200 {
		return nil, fmt.Errorf("Source returned HTTP %d", r.StatusCode)
	}
	if r.ContentLength > limit {
		return nil, errors.New("Image exceeds size limit")
	}
	b, e := io.ReadAll(io.LimitReader(r.Body, limit+1))
	if len(b) > int(limit) {
		return nil, errors.New("Response exceeds size limit")
	}
	return b, e
}
func forbidden(tags string) bool {
	for _, t := range strings.Fields(strings.ToLower(tags)) {
		// Conservative normalization catches prefix, underscore and case variants.
		compact := regexp.MustCompile(`[^a-z0-9]`).ReplaceAllString(t, "")
		if strings.Contains(compact, "loli") || strings.Contains(compact, "shota") {
			return true
		}
	}
	return false
}
func allowedMode(mode string, nsfw *bool) bool {
	if nsfw == nil {
		return false
	}
	switch mode {
	case "Block NSFW":
		return !*nsfw
	case "Only NSFW":
		return *nsfw
	case "Show everything":
		return true
	}
	return false
}

type moderationTags []string

func (t *moderationTags) UnmarshalJSON(b []byte) error {
	var raw []json.RawMessage
	if err := json.Unmarshal(b, &raw); err != nil {
		return err
	}
	if raw == nil {
		return errors.New("Missing moderation tags")
	}
	*t = moderationTags{}
	for _, entry := range raw {
		var name string
		if json.Unmarshal(entry, &name) != nil {
			var tag struct {
				Name *string `json:"name"`
			}
			if err := json.Unmarshal(entry, &tag); err != nil || tag.Name == nil {
				return errors.New("Invalid moderation tag")
			}
			name = *tag.Name
		}
		*t = append(*t, name)
	}
	return nil
}
func fetchURL(s string) error {
	if err := safeURL(s); err != nil {
		return err
	}
	u, _ := url.Parse(s)
	switch strings.ToLower(u.Hostname()) {
	case "nekos.moe", "api.waifu.im", "cdn.waifu.im", "danbooru.donmai.us", "cdn.donmai.us":
		return nil
	}
	return errors.New("Image host is not an approved provider")
}
func (a *App) metadata(ctx context.Context, p Preferences) (Picture, string, error) {
	pic := Picture{Source: p.Source}
	var imageURL, id string
	switch p.Source {
	case "catgirl":
		query := ""
		if p.Mode == "Block NSFW" {
			query = "?nsfw=false"
		} else if p.Mode == "Only NSFW" {
			query = "?nsfw=true"
		}
		b, e := a.get(ctx, "https://nekos.moe/api/v1/random/image"+query, 2<<20)
		if e != nil {
			return pic, "", e
		}
		var d struct {
			Images []struct {
				ID     string   `json:"id"`
				Artist string   `json:"artist"`
				NSFW   *bool    `json:"nsfw"`
				Tags   []string `json:"tags"`
			} `json:"images"`
		}
		if e = json.Unmarshal(b, &d); e != nil {
			return pic, "", e
		}
		if len(d.Images) == 0 {
			return pic, "", errors.New("No images found")
		}
		i := d.Images[0]
		if !allowedMode(p.Mode, i.NSFW) || i.Tags == nil || forbidden(strings.Join(i.Tags, " ")) {
			return pic, "", errors.New("Image blocked by moderation")
		}
		id = i.ID
		pic.Artist = i.Artist
		pic.Link = "https://nekos.moe/post/" + url.PathEscape(id)
		imageURL = "https://nekos.moe/image/" + url.PathEscape(id)
		pic.Filename = "nekos.moe_"
	case "waifu":
		mode := "False"
		if p.Mode == "Only NSFW" {
			mode = "True"
		} else if p.Mode == "Show everything" {
			mode = "All"
		}
		b, e := a.get(ctx, "https://api.waifu.im/images?IsNsfw="+mode, 2<<20)
		if e != nil {
			return pic, "", e
		}
		var d struct {
			Items []struct {
				ID      json.Number    `json:"id"`
				URL     string         `json:"url"`
				Source  string         `json:"source"`
				NSFW    *bool          `json:"isNsfw"`
				Tags    moderationTags `json:"tags"`
				Artists []struct {
					Name string `json:"name"`
				} `json:"artists"`
			} `json:"items"`
		}
		if e = json.Unmarshal(b, &d); e != nil {
			return pic, "", e
		}
		if len(d.Items) == 0 {
			return pic, "", errors.New("No images found")
		}
		i := d.Items[0]
		if !allowedMode(p.Mode, i.NSFW) || i.Tags == nil || forbidden(strings.Join(i.Tags, " ")) {
			return pic, "", errors.New("Image blocked by moderation")
		}
		id = i.ID.String()
		imageURL = i.URL
		pic.Link = i.Source
		if len(i.Artists) > 0 {
			pic.Artist = i.Artists[0].Name
		}
		pic.Filename = "waifu.im_"
	case "danbooru":
		for retry := 0; retry < 5; retry++ {
			tags, tagErr := parseTags(p.Tags)
			if tagErr != nil {
				return pic, "", tagErr
			}
			if p.Mode == "Block NSFW" {
				tags += " rating:general"
			} else if p.Mode == "Only NSFW" {
				tags += " rating:explicit"
			}
			q := url.Values{"limit": {"1"}, "random": {"true"}, "tags": {strings.TrimSpace(tags)}}
			b, e := a.get(ctx, "https://danbooru.donmai.us/posts.json?"+q.Encode(), 2<<20)
			if e != nil {
				return pic, "", e
			}
			var posts []struct {
				ID     int    `json:"id"`
				File   string `json:"file_url"`
				Tags   string `json:"tag_string"`
				Artist string `json:"tag_string_artist"`
				Rating string `json:"rating"`
			}
			if e = json.Unmarshal(b, &posts); e != nil {
				return pic, "", e
			}
			if len(posts) == 0 {
				return pic, "", errors.New("No results for these search tags")
			}
			i := posts[0]
			if i.Tags == "" || forbidden(i.Tags) || !strings.Contains("gqse", i.Rating) || len(i.Rating) != 1 || (p.Mode == "Block NSFW" && i.Rating != "g") || (p.Mode == "Only NSFW" && i.Rating != "e") {
				continue
			}
			id = fmt.Sprint(i.ID)
			imageURL = i.File
			pic.Link = "https://danbooru.donmai.us/posts/" + id
			if artists := strings.Fields(i.Artist); len(artists) > 0 {
				pic.Artist = artists[0]
			}
			pic.Filename = "danbooru_"
			break
		}
	}
	if imageURL != "" {
		if err := fetchURL(imageURL); err != nil {
			return pic, "", err
		}
	}
	if imageURL == "" {
		return pic, "", errors.New("No suitable image found")
	}
	id = regexp.MustCompile(`[^a-zA-Z0-9_-]`).ReplaceAllString(id, "")
	if id == "" {
		id = fmt.Sprint(time.Now().Unix())
	}
	pic.Filename += id
	if safeURL(pic.Link) != nil {
		pic.Link = ""
	}
	return pic, imageURL, nil
}
func (a *App) Reload() (Picture, error) {
	a.mu.Lock()
	if a.busy {
		a.mu.Unlock()
		return Picture{}, errors.New("An image is already loading")
	}
	a.busy = true
	p := a.prefs
	a.mu.Unlock()
	defer func() { a.mu.Lock(); a.busy = false; a.mu.Unlock() }()
	ctx, cancel := context.WithTimeout(a.fetchCtx, 70*time.Second)
	defer cancel()
	metaCtx, metaCancel := context.WithTimeout(ctx, 40*time.Second)
	pic, u, e := a.metadata(metaCtx, p)
	metaCancel()
	if e != nil {
		return Picture{}, e
	}
	b, e := a.get(ctx, u, maxImage)
	if e != nil {
		return Picture{}, e
	}
	cfg, format, e := image.DecodeConfig(bytes.NewReader(b))
	if e != nil {
		return Picture{}, errors.New("Source did not return a supported image")
	}
	if cfg.Width <= 0 || cfg.Height <= 0 || int64(cfg.Width)*int64(cfg.Height) > 40_000_000 {
		return Picture{}, errors.New("Image dimensions exceed safe limits")
	}
	mime := "image/" + format
	ext := format
	if format == "jpeg" {
		ext = "jpg"
	}
	pic.Filename += "." + ext
	pic.Width = cfg.Width
	pic.Height = cfg.Height
	pic.Data = "data:" + mime + ";base64," + base64.StdEncoding.EncodeToString(b)
	a.mu.Lock()
	defer a.mu.Unlock()
	if a.prefs.Source != p.Source || a.prefs.Mode != p.Mode || a.prefs.Tags != p.Tags {
		return Picture{}, errors.New("Settings changed; refresh to load the new selection")
	}
	a.raw = b
	a.picture = pic
	return pic, nil
}
func (a *App) Save() (string, error) {
	a.mu.Lock()
	b := append([]byte(nil), a.raw...)
	name := a.picture.Filename
	a.mu.Unlock()
	if len(b) == 0 {
		return "", errors.New("Load an image before saving")
	}
	path, e := runtime.SaveFileDialog(a.ctx, runtime.SaveDialogOptions{Title: "Save image", DefaultFilename: name})
	if e != nil || path == "" {
		return "", e
	}
	return path, os.WriteFile(path, b, 0644)
}
func (a *App) OpenArtist() {
	a.mu.Lock()
	link := a.picture.Link
	a.mu.Unlock()
	if safeURL(link) == nil {
		runtime.BrowserOpenURL(a.ctx, link)
	}
}
func (a *App) Quit() { runtime.Quit(a.ctx) }

func (a *App) DemoMode() bool { return os.Getenv("CATGIRLGO_DEMO") == "1" }
