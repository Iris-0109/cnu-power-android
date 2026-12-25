package main

import (
	"bufio"
	"context"
	"encoding/binary"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"os/signal"
	"strconv"
	"strings"
	"syscall"
	"time"

	_ "golang.org/x/crypto/x509roots/fallback"
	"tailscale.com/net/netmon"
	"tailscale.com/tsnet"
)

type readyMsg struct {
	Ready bool   `json:"ready"`
	Proxy string `json:"proxy,omitempty"`
	IP    string `json:"ip,omitempty"`
	Error string `json:"error,omitempty"`
}

var dnsServers = []string{
	"223.5.5.5:53",
	"119.29.29.29:53",
	"[2400:3200::1]:53",
	"[2402:4e00::]:53",
	"8.8.8.8:53",
}

func setupAndroidInterfaces() {
	initAndroidNetmon()
	netmon.RegisterInterfaceGetter(func() ([]netmon.Interface, error) {
		var addrs []net.Addr
		if c, err := net.DialTimeout("udp4", "223.5.5.5:53", 80*time.Millisecond); err == nil {
			if ua, ok := c.LocalAddr().(*net.UDPAddr); ok && ua.IP != nil {
				addrs = append(addrs, &net.IPNet{IP: ua.IP, Mask: net.CIDRMask(24, 32)})
			}
			c.Close()
		}
		if c, err := net.DialTimeout("udp6", "[2400:3200::1]:53", 80*time.Millisecond); err == nil {
			if ua, ok := c.LocalAddr().(*net.UDPAddr); ok && ua.IP != nil {
				addrs = append(addrs, &net.IPNet{IP: ua.IP, Mask: net.CIDRMask(64, 128)})
			}
			c.Close()
		}
		if len(addrs) == 0 {
			addrs = append(addrs, &net.IPNet{IP: net.IPv4(10, 0, 0, 2), Mask: net.CIDRMask(24, 32)})
		}
		return []netmon.Interface{
			{
				Interface: &net.Interface{
					Index: 1,
					MTU:   65536,
					Name:  "lo",
					Flags: net.FlagUp | net.FlagLoopback | net.FlagRunning,
				},
				AltAddrs: []net.Addr{
					&net.IPNet{IP: net.IPv4(127, 0, 0, 1), Mask: net.CIDRMask(8, 32)},
				},
			},
			{
				Interface: &net.Interface{
					Index: 2,
					MTU:   1500,
					Name:  "net0",
					Flags: net.FlagUp | net.FlagBroadcast | net.FlagMulticast | net.FlagRunning,
				},
				AltAddrs: addrs,
			},
		}, nil
	})
}

func setupAndroidResolver() {
	dialer := &net.Dialer{Timeout: 3 * time.Second}
	net.DefaultResolver = &net.Resolver{
		PreferGo: true,
		Dial: func(ctx context.Context, network, _ string) (net.Conn, error) {
			var lastErr error
			for _, addr := range dnsServers {
				c, err := dialer.DialContext(ctx, network, addr)
				if err == nil {
					return c, nil
				}
				lastErr = err
			}
			return nil, lastErr
		},
	}
}

func dialViaSocks5(ctx context.Context, srv *tsnet.Server, upstream, targetAddr string) (net.Conn, error) {
	host, portStr, err := net.SplitHostPort(targetAddr)
	if err != nil {
		return nil, err
	}
	port, err := strconv.Atoi(portStr)
	if err != nil || port <= 0 || port > 65535 {
		return nil, fmt.Errorf("invalid port: %s", portStr)
	}
	if len(host) > 255 {
		return nil, errors.New("hostname too long")
	}

	conn, err := srv.Dial(ctx, "tcp", upstream)
	if err != nil {
		return nil, fmt.Errorf("tsnet dial %s: %w", upstream, err)
	}

	deadline, ok := ctx.Deadline()
	if !ok {
		deadline = time.Now().Add(15 * time.Second)
	}
	_ = conn.SetDeadline(deadline)

	// SOCKS5 greeting: version 5, 1 method, NO AUTH (0x00)
	if _, err := conn.Write([]byte{0x05, 0x01, 0x00}); err != nil {
		conn.Close()
		return nil, err
	}
	var greetResp [2]byte
	if _, err := io.ReadFull(conn, greetResp[:]); err != nil {
		conn.Close()
		return nil, err
	}
	if greetResp[0] != 0x05 || greetResp[1] != 0x00 {
		conn.Close()
		return nil, fmt.Errorf("socks5 auth rejected: %v", greetResp)
	}

	// SOCKS5 CONNECT with domain name (0x03) so dorm-router resolves campus DNS
	req := make([]byte, 0, 7+len(host))
	req = append(req, 0x05, 0x01, 0x00, 0x03, byte(len(host)))
	req = append(req, host...)
	var pbuf [2]byte
	binary.BigEndian.PutUint16(pbuf[:], uint16(port))
	req = append(req, pbuf[:]...)

	if _, err := conn.Write(req); err != nil {
		conn.Close()
		return nil, err
	}

	var hdr [4]byte
	if _, err := io.ReadFull(conn, hdr[:]); err != nil {
		conn.Close()
		return nil, err
	}
	if hdr[0] != 0x05 || hdr[1] != 0x00 {
		conn.Close()
		return nil, fmt.Errorf("socks5 connect failed: code %d", hdr[1])
	}

	// Drain bound address
	var skipLen int
	switch hdr[3] {
	case 0x01:
		skipLen = 4 + 2
	case 0x04:
		skipLen = 16 + 2
	case 0x03:
		var lb [1]byte
		if _, err := io.ReadFull(conn, lb[:]); err != nil {
			conn.Close()
			return nil, err
		}
		skipLen = int(lb[0]) + 2
	default:
		conn.Close()
		return nil, fmt.Errorf("socks5 unknown atyp: %d", hdr[3])
	}
	if _, err := io.CopyN(io.Discard, conn, int64(skipLen)); err != nil {
		conn.Close()
		return nil, err
	}

	_ = conn.SetDeadline(time.Time{})
	return conn, nil
}

func emit(msg readyMsg) {
	b, _ := json.Marshal(msg)
	fmt.Println(string(b))
	_ = os.Stdout.Sync()
}

func main() {
	stateDir := flag.String("state", "", "tsnet state directory")
	authKey := flag.String("authkey", "", "tailscale auth key")
	hostname := flag.String("hostname", "dorm-power-app", "tailscale node hostname")
	upstream := flag.String("upstream", "100.72.213.55:18080", "router socks5 upstream")
	listenAddr := flag.String("listen", "127.0.0.1:0", "local HTTP proxy listen address")
	flag.Parse()

	log.SetOutput(os.Stderr)
	setupAndroidResolver()
	setupAndroidInterfaces()

	if *stateDir == "" {
		emit(readyMsg{Ready: false, Error: "missing -state"})
		os.Exit(2)
	}
	if err := os.MkdirAll(*stateDir, 0o700); err != nil {
		emit(readyMsg{Ready: false, Error: err.Error()})
		os.Exit(2)
	}

	srv := &tsnet.Server{
		Dir:       *stateDir,
		Hostname:  *hostname,
		AuthKey:   strings.TrimSpace(*authKey),
		Ephemeral: false,
		Logf:      func(string, ...any) {},
	}
	defer srv.Close()

	upCtx, upCancel := context.WithTimeout(context.Background(), 35*time.Second)
	defer upCancel()

	status, err := srv.Up(upCtx)
	if err != nil {
		emit(readyMsg{Ready: false, Error: "tsnet 启动失败: " + err.Error()})
		os.Exit(1)
	}

	tsIP := ""
	if status != nil && len(status.TailscaleIPs) > 0 {
		tsIP = status.TailscaleIPs[0].String()
	}

	ln, err := net.Listen("tcp", *listenAddr)
	if err != nil {
		emit(readyMsg{Ready: false, Error: err.Error()})
		os.Exit(1)
	}
	defer ln.Close()

	transport := &http.Transport{
		DialContext: func(ctx context.Context, network, addr string) (net.Conn, error) {
			return dialViaSocks5(ctx, srv, *upstream, addr)
		},
		ForceAttemptHTTP2:     false,
		MaxIdleConns:          16,
		IdleConnTimeout:       60 * time.Second,
		TLSHandshakeTimeout:   15 * time.Second,
		ResponseHeaderTimeout: 20 * time.Second,
	}

	routerHost, _, err := net.SplitHostPort(*upstream)
	if err != nil || routerHost == "" {
		routerHost = "100.72.213.55"
	}
	directRouterClient := srv.HTTPClient()
	directRouterClient.Timeout = 15 * time.Second

	handler := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Method == http.MethodGet && r.URL.Path == "/__tsbridge/status" && r.Host != "" && strings.HasPrefix(r.Host, "127.0.0.1") {
			w.Header().Set("Content-Type", "application/json")
			_ = json.NewEncoder(w).Encode(readyMsg{Ready: true, Proxy: ln.Addr().String(), IP: tsIP})
			return
		}

		// Fast single-RTT direct path to dorm-router CGI over WireGuard (no SOCKS5, no double TLS)
		if r.Method == http.MethodGet && r.URL.Path == "/__router/power-fast" && strings.HasPrefix(r.Host, "127.0.0.1") {
			targetURL := "http://" + routerHost + "/cgi-bin/power-fast"
			if r.URL.RawQuery != "" {
				targetURL += "?" + r.URL.RawQuery
			}
			req, reqErr := http.NewRequestWithContext(r.Context(), http.MethodGet, targetURL, nil)
			if reqErr != nil {
				http.Error(w, reqErr.Error(), http.StatusInternalServerError)
				return
			}
			resp, respErr := directRouterClient.Do(req)
			if respErr != nil {
				http.Error(w, respErr.Error(), http.StatusBadGateway)
				return
			}
			defer resp.Body.Close()
			w.Header().Set("Content-Type", "application/json; charset=utf-8")
			w.WriteHeader(resp.StatusCode)
			_, _ = io.Copy(w, resp.Body)
			return
		}

		if r.Method == http.MethodConnect {
			dialCtx, cancel := context.WithTimeout(r.Context(), 15*time.Second)
			defer cancel()
			targetConn, err := dialViaSocks5(dialCtx, srv, *upstream, r.Host)
			if err != nil {
				http.Error(w, err.Error(), http.StatusBadGateway)
				return
			}
			hj, ok := w.(http.Hijacker)
			if !ok {
				targetConn.Close()
				http.Error(w, "hijack unsupported", http.StatusInternalServerError)
				return
			}
			clientConn, bufRW, err := hj.Hijack()
			if err != nil {
				targetConn.Close()
				return
			}
			_, _ = clientConn.Write([]byte("HTTP/1.1 200 Connection Established\r\n\r\n"))

			// Flush any buffered bytes from client
			if bufRW != nil && bufRW.Reader.Buffered() > 0 {
				buffered, _ := bufRW.Reader.Peek(bufRW.Reader.Buffered())
				if len(buffered) > 0 {
					_, _ = targetConn.Write(buffered)
				}
			}

			done := make(chan struct{}, 2)
			go func() {
				_, _ = io.Copy(targetConn, clientConn)
				done <- struct{}{}
			}()
			go func() {
				_, _ = io.Copy(clientConn, targetConn)
				done <- struct{}{}
			}()
			<-done
			targetConn.Close()
			clientConn.Close()
			return
		}

		// Plain HTTP proxy request
		outReq := r.Clone(r.Context())
		outReq.RequestURI = ""
		if outReq.URL.Scheme == "" {
			outReq.URL.Scheme = "http"
		}
		if outReq.URL.Host == "" {
			outReq.URL.Host = r.Host
		}
		resp, err := transport.RoundTrip(outReq)
		if err != nil {
			http.Error(w, err.Error(), http.StatusBadGateway)
			return
		}
		defer resp.Body.Close()
		for k, vals := range resp.Header {
			for _, v := range vals {
				w.Header().Add(k, v)
			}
		}
		w.WriteHeader(resp.StatusCode)
		_, _ = io.Copy(w, resp.Body)
	})

	httpSrv := &http.Server{Handler: handler}
	go func() {
		_ = httpSrv.Serve(ln)
	}()

	emit(readyMsg{
		Ready: true,
		Proxy: ln.Addr().String(),
		IP:    tsIP,
	})

	// Exit cleanly if parent closes stdin or sends SIGTERM/SIGINT
	sigCh := make(chan os.Signal, 1)
	signal.Notify(sigCh, syscall.SIGINT, syscall.SIGTERM)
	stdinClosed := make(chan struct{})
	go func() {
		reader := bufio.NewReader(os.Stdin)
		for {
			_, err := reader.ReadByte()
			if err != nil {
				close(stdinClosed)
				return
			}
		}
	}()

	select {
	case <-sigCh:
	case <-stdinClosed:
	}

	shutCtx, shutCancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer shutCancel()
	_ = httpSrv.Shutdown(shutCtx)
}
