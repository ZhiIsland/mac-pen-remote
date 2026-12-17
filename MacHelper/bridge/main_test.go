package main

import (
	"crypto/tls"
	"crypto/x509"
	"encoding/base64"
	"encoding/binary"
	"encoding/json"
	"io"
	"net"
	"os"
	"path/filepath"
	"testing"
	"time"
)

func sandbox(t *testing.T) (*helper, string) {
	t.Helper()
	dir := t.TempDir()
	root, err := os.OpenRoot(dir)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { root.Close() })
	return &helper{root: root, key: "test-token"}, dir
}

func TestFileRoundTrip(t *testing.T) {
	h, dir := sandbox(t)
	if err := os.Mkdir(filepath.Join(dir, "测试"), 0700); err != nil {
		t.Fatal(err)
	}
	data := base64.StdEncoding.EncodeToString([]byte("代码\n\x00"))
	req := request{Action: "upload", Path: "测试", Name: "说明.txt", Data: data}
	if _, err := h.run(req); err != nil {
		t.Fatal(err)
	}
	if _, err := h.run(req); err == nil {
		t.Fatal("overwrote existing file")
	}
	req.Action = "rename"
	req.ID = "readme.txt"
	if _, err := h.run(req); err != nil {
		t.Fatal(err)
	}
	req.Action = "download"
	if _, err := h.run(req); err == nil {
		t.Fatal("previous name still accessible")
	}
	req.Name = req.ID
	result, err := h.run(req)
	if err != nil || result["data"] != data {
		t.Fatalf("round trip failed %v", err)
	}
}

func TestFileBoundary(t *testing.T) {
	h, dir := sandbox(t)
	other := t.TempDir()
	if err := os.WriteFile(filepath.Join(other, "secret"), []byte("secret"), 0600); err != nil {
		t.Fatal(err)
	}
	if err := os.Symlink(other, filepath.Join(dir, "link")); err != nil {
		t.Fatal(err)
	}
	if err := os.Symlink(filepath.Join(other, "secret"), filepath.Join(dir, "item")); err != nil {
		t.Fatal(err)
	}
	for _, r := range []request{
		{Action: "list", Path: "link"},
		{Action: "list", Path: ".."},
		{Action: "list", Path: "/tmp"},
		{Action: "list", Path: "a/../b"},
		{Action: "list", Path: ".hidden"},
		{Action: "download", Path: ".", Name: "item"},
		{Action: "upload", Path: ".", Name: "../overwrite"},
		{Action: "upload", Path: ".", Name: "one/two"},
		{Action: "upload", Path: ".", Name: ".hidden"},
		{Action: "open", Path: ".", Name: "x"},
	} {
		if _, err := h.run(r); err == nil {
			t.Errorf("accepted forbidden %v", r)
		}
	}
	if _, err := (&helper{}).run(request{Action: "list", Path: "."}); err == nil {
		t.Fatal("shared by default")
	}
}

func TestAuthenticatedTLS(t *testing.T) {
	h, _ := sandbox(t)
	cert, pin, err := certificate()
	if err != nil || len(pin) != 43 {
		t.Fatal("no certificate")
	}
	leaf, err := x509.ParseCertificate(cert.Certificate[0])
	if err != nil {
		t.Fatal(err)
	}
	roots := x509.NewCertPool()
	roots.AddCert(leaf)
	// A test-only certificate issued directly by its own trust anchor.
	for _, key := range []string{"test-token", "wrong-key!"} {
		a, b := net.Pipe()
		go h.serve(tls.Server(a, &tls.Config{Certificates: []tls.Certificate{cert}, MinVersion: tls.VersionTLS12}))
		b.SetDeadline(time.Now().Add(3 * time.Second))
		client := tls.Client(b, &tls.Config{RootCAs: roots, ServerName: "mac-pen-helper.local", MinVersion: tls.VersionTLS12})
		if err := client.Handshake(); err != nil {
			t.Fatal(err)
		}
		if err := binary.Write(client, binary.BigEndian, uint32(len(key))); err != nil {
			t.Fatal(err)
		}
		if _, err := io.WriteString(client, key); err != nil {
			t.Fatal(err)
		}
		var n uint32
		if key != h.key {
			if binary.Read(client, binary.BigEndian, &n) == nil {
				t.Fatal("unauthenticated response")
			}
			b.Close()
			continue
		}
		msg, _ := json.Marshal(request{Action: "list", Path: "."})
		if err := binary.Write(client, binary.BigEndian, uint32(len(msg))); err != nil {
			t.Fatal(err)
		}
		if _, err := client.Write(msg); err != nil {
			t.Fatal(err)
		}
		if err := binary.Read(client, binary.BigEndian, &n); err != nil {
			t.Fatal(err)
		}
		payload := make([]byte, n)
		if _, err := io.ReadFull(client, payload); err != nil || string(payload) != "{\"files\":[]}" {
			t.Fatalf("unexpected reply %s %v", payload, err)
		}
		b.Close()
	}
}

func TestPairingSurvivesRestartAndRotatesOnRevoke(t *testing.T) {
	_, pin, token, blob, err := loadIdentity("")
	if err != nil || blob == "" {
		t.Fatal("create identity")
	}
	_, again, restored, _, err := loadIdentity(blob)
	if err != nil || again != pin || restored != token {
		t.Fatal("restart changed pairing")
	}
	_, replacement, newToken, _, err := loadIdentity("")
	if err != nil || replacement == pin || newToken == token {
		t.Fatal("revocation must change both keys")
	}
	if _, _, _, _, err = loadIdentity("invalid"); err == nil {
		t.Fatal("silently replaced a corrupt identity")
	}
}
