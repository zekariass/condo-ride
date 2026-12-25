package com.condoride.api.platform.ratelimit;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IpBucketTest {

	@Test
	void ipv4AddressesCountOneByOne() {
		assertThat(RateLimiter.ipBucket("203.0.113.7")).isEqualTo("203.0.113.7");
		assertThat(RateLimiter.ipBucket("203.0.113.8")).isNotEqualTo(RateLimiter.ipBucket("203.0.113.7"));
	}

	@Test
	void ipv6AddressesCountPerSlash64() {
		String a = RateLimiter.ipBucket("2001:db8:1234:5678:aaaa::1");
		assertThat(a).isEqualTo(RateLimiter.ipBucket("2001:db8:1234:5678:ffff:eeee:dddd:cccc"))
			.isEqualTo(RateLimiter.ipBucket("[2001:0db8:1234:5678::9]"))
			.isEqualTo(RateLimiter.ipBucket("2001:db8:1234:5678::1%eth0"))
			.isEqualTo("20010db812345678::/64");
		assertThat(RateLimiter.ipBucket("2001:db8:1234:5679::1")).isNotEqualTo(a);
	}

	@Test
	void ipv4MappedAddressesCountAsIpv4() {
		assertThat(RateLimiter.ipBucket("::ffff:203.0.113.7")).isEqualTo("203.0.113.7");
	}

	@Test
	void somethingThatIsNotAnAddressIsNeverResolved() {
		assertThat(RateLimiter.ipBucket("example.com")).isEqualTo("example.com");
		assertThat(RateLimiter.ipBucket(null)).isEqualTo("unknown");
	}

}
