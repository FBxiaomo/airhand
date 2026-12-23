//! Explicit, IPv4-only local-network bootstrap for the existing QUIC relay.
//! The subnet is an admission filter, never an authentication credential.
//! Keep the normal Noise pairing and pinned TLS identity for every session.

use std::net::{IpAddr, Ipv4Addr, SocketAddr};

use anyhow::{Context, Result, ensure};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct LanScope {
    ip: Ipv4Addr,
    prefix: u8,
    port: u16,
}

impl LanScope {
    pub fn parse(cidr: &str, port: Option<&str>) -> Result<Self> {
        let (ip, prefix) = cidr.split_once('/').context(
            "LAN scope must be a local IPv4 address plus its subnet prefix (e.g. 192.168.1.25/24)",
        )?;
        let ip: Ipv4Addr = ip.parse().context("LAN scope must use an IPv4 address")?;
        let prefix: u8 = prefix.parse().context("invalid LAN prefix length")?;
        let port: u16 = port
            .unwrap_or("4433")
            .parse()
            .context("invalid LAN UDP port")?;
        ensure!(port != 0, "LAN UDP port must be nonzero");
        // Don't accept wildcard, loopback, a public IP, or a prefix that spans public addresses.
        let private_prefix = match ip.octets() {
            [10, ..] => 8,
            [172, second, ..] if (16..=31).contains(&second) => 12,
            [192, 168, ..] => 16,
            _ => anyhow::bail!("LAN scope must use an RFC 1918 private IPv4 address"),
        };
        ensure!(
            (private_prefix..=30).contains(&prefix),
            "LAN prefix must stay inside the private range and contain usable host addresses"
        );
        let scope = Self { ip, prefix, port };
        ensure!(
            scope.allows(IpAddr::V4(ip)),
            "LAN address must be a usable host address, not the subnet or broadcast address"
        );
        Ok(scope)
    }

    fn mask(self) -> u32 {
        u32::MAX << (32 - self.prefix)
    }

    pub fn address(self) -> SocketAddr {
        (self.ip, self.port).into()
    }

    pub fn cidr(self) -> String {
        format!("{}/{}", self.ip, self.prefix)
    }

    pub fn allows(self, peer: IpAddr) -> bool {
        let IpAddr::V4(peer) = peer else { return false };
        let mask = self.mask();
        let network = u32::from(self.ip) & mask;
        let peer = u32::from(peer);
        // Only usable addresses in this subnet, including the host's own address.
        peer & mask == network && peer != network && peer != (network | !mask)
    }
}

/// An existing LAN pin must not silently change because just the key or
/// certificate disappeared. A new, empty directory is safe to initialize.
pub fn check_state(cert: bool, key: bool, db: bool) -> Result<()> {
    ensure!(
        cert == key && (!db || cert),
        "LAN certificate/key incomplete; restore lan-data from backup before restarting"
    );
    Ok(())
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Mode {
    Relay,
    Lan(LanScope),
    Help,
}

impl Mode {
    pub fn parse(args: &[String]) -> Result<Self> {
        match args {
            [] => Ok(Self::Relay),
            [arg] if arg == "--help" || arg == "-h" => Ok(Self::Help),
            [arg, cidr] if arg == "--lan" => Ok(Self::Lan(LanScope::parse(cidr, None)?)),
            [arg, cidr, port] if arg == "--lan" => {
                Ok(Self::Lan(LanScope::parse(cidr, Some(port))?))
            }
            _ => anyhow::bail!("usage: airhand-server [--lan PRIVATE_IPV4/PREFIX [UDP_PORT]]"),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn private_subnet_only_and_usable_local_ipv4() {
        for rejected in [
            "0.0.0.0/0",
            "127.0.0.1/24",
            "8.8.8.8/24",
            "100.64.1.1/24",
            "169.254.1.1/24",
            "172.15.1.1/24",
            "172.32.1.1/24",
            "10.1.2.3/7",
            "172.16.1.2/11",
            "192.168.1.25/15",
            "192.168.1.0/24",
            "192.168.1.255/24",
            "192.168.1.25/31",
            "192.168.1.25/32",
            "192.168.1.25/255",
            "::1/24",
            "192.168.1.25",
        ] {
            assert!(LanScope::parse(rejected, None).is_err(), "{rejected}");
        }
        for accepted in ["10.1.2.3/8", "172.31.4.5/12", "192.168.1.25/24"] {
            assert!(LanScope::parse(accepted, None).is_ok(), "{accepted}");
        }
        assert!(LanScope::parse("192.168.1.25/24", Some("0")).is_err());
        assert!(LanScope::parse("192.168.1.25/24", Some("65536")).is_err());
    }

    #[test]
    fn admission_obeys_actual_prefix_not_just_private_address() {
        let scope = LanScope::parse("192.168.1.130/25", Some("4444")).unwrap();
        assert_eq!(scope.address(), "192.168.1.130:4444".parse().unwrap());
        for admitted in ["192.168.1.129", "192.168.1.130", "192.168.1.254"] {
            assert!(scope.allows(admitted.parse().unwrap()), "{admitted}");
        }
        for denied in [
            "192.168.1.1",
            "192.168.1.128",
            "192.168.1.255",
            "192.168.2.130",
            "10.0.0.1",
            "8.8.8.8",
            "::1",
            "::ffff:192.168.1.130",
        ] {
            assert!(!scope.allows(denied.parse().unwrap()), "{denied}");
        }
    }

    #[test]
    fn partial_identity_loss_does_not_silently_regenerate_a_pin() {
        for cert in [false, true] {
            for key in [false, true] {
                for db in [false, true] {
                    let expected = (!cert && !key && !db) || (cert && key);
                    assert_eq!(check_state(cert, key, db).is_ok(), expected);
                }
            }
        }
    }

    #[test]
    fn never_enable_lan_mode_implicitly() {
        let parse =
            |args: &[&str]| Mode::parse(&args.iter().map(|s| s.to_string()).collect::<Vec<_>>());
        assert_eq!(parse(&[]).unwrap(), Mode::Relay);
        assert_eq!(parse(&["--help"]).unwrap(), Mode::Help);
        assert!(parse(&["--lan"]).is_err());
        assert!(parse(&["--lan", "192.168.1.25/24", "4444", "extra"]).is_err());
        let Mode::Lan(scope) = parse(&["--lan", "192.168.1.25/24"]).unwrap() else {
            panic!("expected explicit LAN mode");
        };
        assert_eq!(scope.address(), "192.168.1.25:4433".parse().unwrap());
    }
}
