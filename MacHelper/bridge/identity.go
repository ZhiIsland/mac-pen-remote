package main

import (
	"bytes"
	"crypto/ecdsa"
	"crypto/rand"
	"crypto/sha256"
	"crypto/tls"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"errors"
	"time"
)

// Only passed over the private parent/child pipes. The parent owns Keychain access.
type identity struct {
	Certificate []byte
	PrivateKey  []byte
	Token       []byte
}

var errIdentity = errors.New("Invalid or expired pairing identity")

func loadIdentity(saved string) (tls.Certificate, string, string, string, error) {
	var id identity
	if saved == "" {
		cert, _, err := certificate()
		if err != nil {
			return tls.Certificate{}, "", "", "", err
		}
		id.Certificate = cert.Certificate[0]
		id.PrivateKey, err = x509.MarshalECPrivateKey(cert.PrivateKey.(*ecdsa.PrivateKey))
		if err != nil {
			return tls.Certificate{}, "", "", "", err
		}
		id.Token = make([]byte, 24)
		if _, err = rand.Read(id.Token); err != nil {
			return tls.Certificate{}, "", "", "", err
		}
		data, err := json.Marshal(id)
		if err != nil {
			return tls.Certificate{}, "", "", "", err
		}
		saved = base64.StdEncoding.EncodeToString(data)
	} else {
		data, err := base64.StdEncoding.DecodeString(saved)
		if err != nil || json.Unmarshal(data, &id) != nil || len(id.Token) != 24 {
			return tls.Certificate{}, "", "", "", errIdentity
		}
	}
	leaf, err := x509.ParseCertificate(id.Certificate)
	if err != nil || time.Now().Before(leaf.NotBefore) || !time.Now().Before(leaf.NotAfter) {
		return tls.Certificate{}, "", "", "", errIdentity
	}
	key, err := x509.ParseECPrivateKey(id.PrivateKey)
	if err != nil {
		return tls.Certificate{}, "", "", "", errIdentity
	}
	public, err := x509.MarshalPKIXPublicKey(key.Public())
	if err != nil || !bytes.Equal(public, leaf.RawSubjectPublicKeyInfo) {
		return tls.Certificate{}, "", "", "", errIdentity
	}
	sum := sha256.Sum256(id.Certificate)
	cert := tls.Certificate{Certificate: [][]byte{id.Certificate}, PrivateKey: key, Leaf: leaf}
	return cert, base64.RawURLEncoding.EncodeToString(sum[:]), base64.RawURLEncoding.EncodeToString(id.Token), saved, nil
}
