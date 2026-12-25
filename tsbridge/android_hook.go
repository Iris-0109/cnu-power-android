//go:build android

package main

import "tailscale.com/net/netmon"

func initAndroidNetmon() {
	netmon.UpdateLastKnownDefaultRouteInterface("net0")
}
