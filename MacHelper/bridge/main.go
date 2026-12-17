// Pen Bridge runs only under the menu application. The parent owns all UI and
// accessibility actions. Requests have no shell, script or global file path API.
package main

import (
	"bufio"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/subtle"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/base64"
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"math/big"
	"net"
	"os"
	"path"
	"strings"
	"sync"
	"time"
)

const maxFile = 16 << 20
const maxFrame = 24 << 20

type object = map[string]any
type request struct {
	Action string `json:"action"`
	ID     string `json:"id,omitempty"`
	Path   string `json:"path,omitempty"`
	Name   string `json:"name,omitempty"`
	Data   string `json:"data,omitempty"`
	Value  int    `json:"value,omitempty"`
}
type helper struct {
	mu   sync.Mutex
	key  string
	root *os.Root
	ui   chan object
}

var invalid = errors.New("Invalid request")

func local(name string) bool {
	if name == "" || name == "." || name == ".." || strings.HasPrefix(name, ".") || strings.ContainsAny(name, "/:\x00\r\n") {
		return false
	}
	return len(name) <= 255
}
func (h *helper) files(r request) (object, error) {
	root := h.root
	if root == nil {
		return nil, errors.New("Select a shared folder on the Mac first")
	}
	if len(r.Path) > 4096 || !localPath(r.Path) {
		return nil, invalid
	}
	// Never follow a user-created symlink, including a symlink to another directory.
	if r.Path != "." {
		sub := ""
		for _, part := range strings.Split(r.Path, "/") {
			sub = path.Join(sub, part)
			info, err := root.Lstat(sub)
			if err != nil || !info.IsDir() {
				return nil, invalid
			}
		}
	}
	dir, err := root.OpenRoot(r.Path)
	if err != nil {
		return nil, invalid
	}
	defer dir.Close()
	if r.Action == "list" {
		f, err := dir.Open(".")
		if err != nil {
			return nil, err
		}
		defer f.Close()
		entries, err := f.ReadDir(1001)
		if err != nil && err != io.EOF {
			return nil, err
		}
		if len(entries) > 1000 {
			return nil, errors.New("Folder exceeds 1000 items")
		}
		rows := []object{}
		for _, e := range entries {
			if !local(e.Name()) {
				continue
			}
			info, err := e.Info()
			if err == nil && (info.IsDir() || info.Mode().IsRegular()) {
				rows = append(rows, object{"name": e.Name(), "dir": info.IsDir(), "size": info.Size()})
			}
		}
		return object{"files": rows}, nil
	}
	if !local(r.Name) {
		return nil, invalid
	}
	if r.Action == "upload" {
		data, err := base64.StdEncoding.DecodeString(r.Data)
		if err != nil || len(data) > maxFile {
			return nil, errors.New("File exceeds 16 MiB or is invalid")
		}
		f, err := dir.OpenFile(r.Name, os.O_WRONLY|os.O_CREATE|os.O_EXCL, 0600)
		if err != nil {
			return nil, err
		}
		_, err = f.Write(data)
		closeErr := f.Close()
		if err != nil || closeErr != nil {
			dir.Remove(r.Name)
			return nil, errors.New("Upload failed")
		}
		return object{}, nil
	}
	info, err := dir.Lstat(r.Name)
	if err != nil || !info.Mode().IsRegular() {
		return nil, invalid
	}
	if r.Action == "rename" {
		if !local(r.ID) {
			return nil, invalid
		}
		// Hard-link + unlink cannot replace another name, even when the destination
		// appears between the existence check and the actual operation.
		if err := dir.Link(r.Name, r.ID); err != nil {
			return nil, err
		}
		if err := dir.Remove(r.Name); err != nil {
			return nil, err
		}
		return object{}, nil
	}
	if r.Action != "download" {
		return nil, invalid
	}
	f, err := dir.Open(r.Name)
	if err != nil {
		return nil, err
	}
	defer f.Close()
	bytes, err := io.ReadAll(io.LimitReader(f, maxFile+1))
	if err != nil || len(bytes) > maxFile {
		return nil, errors.New("Cannot read file or exceeds 16 MiB")
	}
	return object{"data": base64.StdEncoding.EncodeToString(bytes)}, nil
}
func localPath(p string) bool {
	if p == "." {
		return true
	}
	for _, part := range strings.Split(p, "/") {
		if !local(part) {
			return false
		}
	}
	return true
}
func (h *helper) run(r request) (object, error) {
	h.mu.Lock()
	defer h.mu.Unlock()
	switch r.Action {
	case "list", "upload", "download", "rename":
		return h.files(r)
	case "apps", "windows", "focus", "launch", "status", "volume", "lock":
		// Forward only the typed fields needed by the native API.
		if len(r.ID) > 512 {
			return nil, invalid
		}
		if err := json.NewEncoder(os.Stdout).Encode(object{"action": r.Action, "id": r.ID, "value": r.Value}); err != nil {
			return nil, err
		}
		select {
		case result := <-h.ui:
			return result, nil
		case <-time.After(30 * time.Second):
			// Do not allow a late reply to be attributed to a different request.
			os.Exit(1)
		}
	}
	return nil, invalid
}
func (h *helper) serve(c net.Conn) {
	defer c.Close()
	c.SetDeadline(time.Now().Add(35 * time.Second))
	var n uint32
	if binary.Read(c, binary.BigEndian, &n) != nil || n == 0 || n > 128 {
		return
	}
	token := make([]byte, n)
	if _, err := io.ReadFull(c, token); err != nil || subtle.ConstantTimeCompare([]byte(h.key), token) != 1 {
		return
	}
	if binary.Read(c, binary.BigEndian, &n) != nil || n == 0 || n > maxFrame {
		return
	}
	payload := make([]byte, n)
	if _, err := io.ReadFull(c, payload); err != nil {
		return
	}
	var r request
	if json.Unmarshal(payload, &r) != nil {
		return
	}
	res, err := h.run(r)
	if err != nil {
		res = object{"error": err.Error()}
	}
	if res == nil {
		return
	}
	data, err := json.Marshal(res)
	if err != nil || len(data) > maxFrame {
		return
	}
	if binary.Write(c, binary.BigEndian, uint32(len(data))) == nil {
		_, _ = c.Write(data)
	}
}
func certificate() (tls.Certificate, string, error) {
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		return tls.Certificate{}, "", err
	}
	now := time.Now()
	template := &x509.Certificate{DNSNames: []string{"mac-pen-helper.local"}, SerialNumber: big.NewInt(now.UnixNano()), Subject: pkix.Name{CommonName: "Mac Pen Remote"}, NotBefore: now.Add(-time.Minute), NotAfter: now.AddDate(5, 0, 0), KeyUsage: x509.KeyUsageDigitalSignature, ExtKeyUsage: []x509.ExtKeyUsage{x509.ExtKeyUsageServerAuth}}
	der, err := x509.CreateCertificate(rand.Reader, template, template, &key.PublicKey, key)
	if err != nil {
		return tls.Certificate{}, "", err
	}
	sum := sha256.Sum256(der)
	return tls.Certificate{Certificate: [][]byte{der}, PrivateKey: key}, base64.RawURLEncoding.EncodeToString(sum[:]), nil
}
func main() {
	input := bufio.NewScanner(os.Stdin)
	input.Buffer(make([]byte, 4096), 4<<20)
	if !input.Scan() {
		return
	}
	var config struct{ Folder, Identity string }
	if json.Unmarshal(input.Bytes(), &config) != nil {
		return
	}
	h := &helper{ui: make(chan object, 1)}
	if config.Folder != "" {
		var err error
		h.root, err = os.OpenRoot(config.Folder)
		if err != nil {
			fmt.Println(`{"error":"Cannot open folder"}`)
			return
		}
		defer h.root.Close()
	}
	cert, pin, token, identity, err := loadIdentity(config.Identity)
	if err != nil {
		fmt.Println(`{"error":"配对凭据无效或证书过期，请在 Pen 菜单撤销旧配对并重新开启。"}`)
		return
	}
	h.key = token
	ln, err := tls.Listen("tcp", ":57682", &tls.Config{Certificates: []tls.Certificate{cert}, MinVersion: tls.VersionTLS12})
	if err != nil {
		fmt.Println(`{"error":"Cannot bind TCP 57682"}`)
		return
	}
	defer ln.Close()
	ready := object{"pair": "mpr1." + pin + "." + h.key}
	if config.Identity == "" {
		ready["identity"] = identity
	}
	if err := json.NewEncoder(os.Stdout).Encode(ready); err != nil {
		return
	}
	go func() {
		for input.Scan() {
			var response object
			if json.Unmarshal(input.Bytes(), &response) != nil {
				break
			}
			h.ui <- response
		}
		os.Exit(0)
	}()
	limit := make(chan struct{}, 8)
	for {
		c, err := ln.Accept()
		if err != nil {
			return
		}
		select {
		case limit <- struct{}{}:
			go func() { defer func() { <-limit }(); h.serve(c) }()
		default:
			c.Close()
		}
	}
}
