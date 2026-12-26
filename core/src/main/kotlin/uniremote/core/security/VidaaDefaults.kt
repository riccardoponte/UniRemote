package uniremote.core.security

/**
 * Identità client predefinita per Hisense VIDAA (mutual TLS sulla porta 36669).
 *
 * È il certificato client RemoteNOW (CN=remoteclientmobile, emesso da RemoteCA) presente
 * nell'app ufficiale RemoteNOW e ripubblicato da diversi progetti open source
 * (es. github.com/owanvik/hisense-mqtt-bridge, licenza MIT). I firmware che accettano
 * questo certificato richiedono la presentazione di un certificato client: senza di esso
 * l'handshake TLS viene rifiutato.
 *
 * I firmware 2024+ che richiedono il certificato dell'app "VIDAA Smart TV"
 * (CN=VidaaAppAndroidV01) possono fornire certificato e chiave in `vidaa.json`.
 */
object VidaaDefaults {
    val clientCertPem: String = """
        -----BEGIN CERTIFICATE-----
        MIIDvTCCAqWgAwIBAgIBAjANBgkqhkiG9w0BAQsFADBnMQswCQYDVQQGEwJDTjER
        MA8GA1UECAwIc2hhbmRvbmcxEDAOBgNVBAcMB3FpbmdkYW8xCzAJBgNVBAoMAmho
        MRMwEQYDVQQLDAptdWx0aW1lZGlhMREwDwYDVQQDDAhSZW1vdGVDQTAeFw0xODA0
        MTkwMjAxMTdaFw00MzA0MTMwMjAxMTdaMGAxCzAJBgNVBAYTAkNOMREwDwYDVQQI
        DAhzaGFuZG9uZzELMAkGA1UECgwCaGgxFDASBgNVBAsMC211bHRpc2NyZWVuMRsw
        GQYDVQQDDBJyZW1vdGVjbGllbnRtb2JpbGUwggEiMA0GCSqGSIb3DQEBAQUAA4IB
        DwAwggEKAoIBAQDu/o3p42CAraBA19IrYteEt8N8dyAvUmEyTVZMwHobwzNUABra
        zUXhmFvduh02q/1y2TblB8dHSf53WKV+5O+sRpD7dc1lbhgoYLmHp3yVxrVDDKTo
        z22fH54LrLm3t2k3j3ShXMbJIBEQqFJxW0P0I4Kj7wktKWBQ1rJjK3gFgHxaRugC
        0oGZuv16M9Dn7tKpg+VX9SQ5Uj6nFjHv5scFUOBC7rPPlcFNQhkZT4Mdg/fcCFlJ
        0hF5R6BDniRkRLEmsyNWhFSUf6UKDcNIDuPlcjYEmZNB5p4OGVWt0c/A5q057ZVO
        RsSq9dwUgkSjj4Zz8nGK1lf3P5KVFMdocvzDAgMBAAGjezB5MAkGA1UdEwQCMAAw
        LAYJYIZIAYb4QgENBB8WHU9wZW5TU0wgR2VuZXJhdGVkIENlcnRpZmljYXRlMB0G
        A1UdDgQWBBSoDVzwztBO4zBMk73za2OMYSa+3DAfBgNVHSMEGDAWgBQjQIKRqSQG
        hzF4k4+glDyqSfz8OzANBgkqhkiG9w0BAQsFAAOCAQEAgrk7ZK0/eGlY8uqAql25
        R+cm17C+3MAvAj7yuU889CewPDPTtZmM05/1i0bV1oo2Pp9fLf0dxLovTwBpvAN8
        lcxYNPxbZ824+sSncwx2AujmTJk7eIUoHczhluiU6rapK8apkU/iN4GNcBZkbccn
        1FghvHaAKmUefzOwbY2LOAd7Z1KhKmf6MyL7RqN8LAgx3i2uiW1GM4C8KeFxZ090
        9+e4R6eufW/V+58/HJtF9jECeNikLvJpxveCC6Q/N49s72hHZC0L0NeJ7GNKzoOi
        8lXL5QgNGCg/bawsx9q5YvWLsDOVJIEhWv3MxmnC/reIeDf7iMEK3BP5E4u8uTzJ
        Hg==
        -----END CERTIFICATE-----
    """.trimIndent()

    val clientKeyPem: String = """
        -----BEGIN PRIVATE KEY-----
        MIIEvwIBADANBgkqhkiG9w0BAQEFAASCBKkwggSlAgEAAoIBAQDu/o3p42CAraBA
        19IrYteEt8N8dyAvUmEyTVZMwHobwzNUABrazUXhmFvduh02q/1y2TblB8dHSf53
        WKV+5O+sRpD7dc1lbhgoYLmHp3yVxrVDDKToz22fH54LrLm3t2k3j3ShXMbJIBEQ
        qFJxW0P0I4Kj7wktKWBQ1rJjK3gFgHxaRugC0oGZuv16M9Dn7tKpg+VX9SQ5Uj6n
        FjHv5scFUOBC7rPPlcFNQhkZT4Mdg/fcCFlJ0hF5R6BDniRkRLEmsyNWhFSUf6UK
        DcNIDuPlcjYEmZNB5p4OGVWt0c/A5q057ZVORsSq9dwUgkSjj4Zz8nGK1lf3P5KV
        FMdocvzDAgMBAAECggEBAIwImx5wHBtJoJxd2MeTIrSg9+n14uXXXxwaNHbEUMfz
        mB+f8BxEKq4El89TPcrK+7ZPj9qitCEROgiz6ERx3/0RW+H7JF5KI92EzzCs8lLQ
        G2UuA3JmF9UksXYlvqvmy7/CTpQ9yDwQje80sRm6YBast99WMApGNCkpo1x4G9sc
        S994P5wQwE+aC4encNDfrbPmDco2vjTIhVmcFJ9hxfPvkZbecxlMnKnh1eQtLYzB
        DxWTTtpKzCg+EDhp67aE9MlB/HJ06hCHyrt/QaUGfrAa0lGOOJq2tHK+D7ZCi1BW
        Y7FXHwrkgO+PiEtjCex6d4I7gZKoZuO8oIhRbaWvMAECgYEA+d6kCnOk7z+AJFzm
        MuITuASBxTZovguGuQ2hKX479pKLw+ehs0J/srR35SPHeLaAzsuG8Xi5tKNpbnY9
        c/aHfEdj+CYP8k5aWvhuGO3dZYyGTHlDcex4Tmx1ytOeC74RWJxHRPWg21l29Nfd
        MmlW2+UW8+TEDPY/if6AGMW4Pd8CgYEA9Nub1OP5wX8sllRuGBnMm14Mx+p6bEnp
        AEB81Nj8DwYKMaWlrq+l6R0RB/jsnaSRe0KfdL1MKN5VSOfevd2gwgET0vJCRhPk
        rlBG8BVyG9ma1Fd+K00CQ2iOMVSIqW6OKDDiXVif2/U51mrc0oz3JXXFR14ck3TR
        El5auO9WVZ0CgYBNxy/o0PaWQn3w07oUPKtGrKB4cudHwO6+y69O6yxfJF69LGz5
        D8oQJnzrpqeAu858kH4AzEOCJxu6drPKVQL3fIFxzOdJ1Xnqt0oOGHzCD2v+ggCs
        hZ8tSjWgXR7lKNTdcEf+/zaDEOYmcMs51fBjonvyj1M3da9xlPbqvyEKoQKBgQDm
        comHI8i7w+VC1tOG+0EGOM3umU/++tC/2/GgoVcZDKYrc6srbUTI0QJmbnDDLU9+
        ooVQaZh0HkxGAXQxXZUfAcSWlEqria2AIS2iZ4ytiW+eyXmFZ0TqDE1HQDgevl4s
        lVV2ZSKO8Y0tsAWEZAd2yhCRypE6docOsp7PzvGCQQKBgQCinwRjA6qjSEUcXwR1
        F7ep46RNe8JGpJ2ZMffneFct8P4fyKYMSY5zZBc9kYSxpgJPZc5Y+V5Tq+vWc4SX
        /QNCZLcC5wMVs2jp8LYruoR0QoQdizpvlKQC2s4UD7Lp12lntJsCDULN9G9lzKUI
        LgVhEy5cFTsByGHGWF6LAKrpHA==
        -----END PRIVATE KEY-----
    """.trimIndent()

    /** Certificato client dell'app «VIDAA Smart TV» (CN=VidaaAppAndroidV01), richiesto dai firmware 2024+. */
    val modernClientCertPem: String = """
        -----BEGIN CERTIFICATE-----
        MIIDvDCCAqSgAwIBAgIBDDANBgkqhkiG9w0BAQsFADBnMQswCQYDVQQGEwJDTjER
        MA8GA1UECAwIc2hhbmRvbmcxEDAOBgNVBAcMB3FpbmdkYW8xCzAJBgNVBAoMAmho
        MRMwEQYDVQQLDAptdWx0aW1lZGlhMREwDwYDVQQDDAhSZW1vdGVDQTAeFw0yNDA2
        MjcxMDQxNTJaFw0zNDA2MjUxMDQxNTJaMF8xCzAJBgNVBAYTAkNOMREwDwYDVQQI
        DAhzaGFuZG9uZzELMAkGA1UECgwCaGgxEzARBgNVBAsMCm11bHRpbWVkaWExGzAZ
        BgNVBAMMElZpZGFhQXBwQW5kcm9pZFYwMTCCASIwDQYJKoZIhvcNAQEBBQADggEP
        ADCCAQoCggEBAMUkrVRx8nnj8IolzFAblAS35n05ybKLJgZxAzWjuTm51zArQSbh
        YOyPFvsKc0c0GW790ckzWCm0FHg2o/NG37EZG6D2TyEFqbxixuDQbRB6SVynfnUp
        VIh6VEGkykODPYM08LaiZvjeJG9ghmofNjSpoKIQFkgxxjLUGry/sIwcO5IrXyYt
        02LnhvmzIz+QzZN1qijxftlXzy5vIt8I/LeVf7qbScA8c4YhjHc5HsO3vycyRQ5B
        aoVadV6sL2XWa1OBzjFXhX1KFA8kLz0ZmAEa5m3v8WeYT07iaHBclgEIZEK4KJp2
        RXZJ/0ChVnJIJjg2lTekPQSwtufYJLx3y/kCAwEAAaN7MHkwCQYDVR0TBAIwADAs
        BglghkgBhvhCAQ0EHxYdT3BlblNTTCBHZW5lcmF0ZWQgQ2VydGlmaWNhdGUwHQYD
        VR0OBBYEFEKhgLa5dw9UunWoQjUiHxv5ZrIQMB8GA1UdIwQYMBaAFCNAgpGpJAaH
        MXiTj6CUPKpJ/Pw7MA0GCSqGSIb3DQEBCwUAA4IBAQBooSaxPNOpxyhciyOW8DWA
        lnCrGId09OL8zn1O73m6fmnb8oY9Xb/pKhIcJfeOxeoToKyoQVaF5OSBNnvlvV+R
        f65U5H3QeufVsbh9m3Rh0smI7s8yGBYO0/E43QNKMpKlYSo1TwGGPcTq9LkdtbVJ
        qrpgg6MapWJ41Smh6jKzGTT4nyjsjK6EnCxMozM0SQBebloAJP9JTBPpO2A2Efe/
        SkJdUHSrzW4mwvVh8Y8LWWuRQE6t01Eitsg5OWnEunyFr0Ums5Pi8yc4JJZf23+b
        oZBOmdTu9oL9JDLBNb/U3jYeMiyw2D7H+kUvnHpIdbq5ZOpz877ihQ4GoCqeB6JS
        -----END CERTIFICATE-----
    """.trimIndent()

    /** Chiave privata (PKCS#8) corrispondente al certificato dell'app «VIDAA Smart TV». */
    val modernClientKeyPem: String = """
        -----BEGIN PRIVATE KEY-----
        MIIEvgIBADANBgkqhkiG9w0BAQEFAASCBKgwggSkAgEAAoIBAQDFJK1UcfJ54/CK
        JcxQG5QEt+Z9OcmyiyYGcQM1o7k5udcwK0Em4WDsjxb7CnNHNBlu/dHJM1gptBR4
        NqPzRt+xGRug9k8hBam8Ysbg0G0Qeklcp351KVSIelRBpMpDgz2DNPC2omb43iRv
        YIZqHzY0qaCiEBZIMcYy1Bq8v7CMHDuSK18mLdNi54b5syM/kM2Tdaoo8X7ZV88u
        byLfCPy3lX+6m0nAPHOGIYx3OR7Dt78nMkUOQWqFWnVerC9l1mtTgc4xV4V9ShQP
        JC89GZgBGuZt7/FnmE9O4mhwXJYBCGRCuCiadkV2Sf9AoVZySCY4NpU3pD0EsLbn
        2CS8d8v5AgMBAAECggEAMhy/no6Ud110oHk5NUe9WXGxujU9SxBJ6ytBCJqEk+Lk
        i08DcbGqpJc+3TNr2DarHGaStBVEHN20slYZWNa0N91NA554wMkiu0tUiIMSpjSf
        f1joMTn/Te3iiwkrjPvIYBjN827Ww/4bvuAHauRiMALKXUe/kjxsyDDYVxBW/VYh
        qioYJckIv1r5TUt/kkMoEw73kC7G8lmU7XMydlJs0MJcgTA+gtUBXweuUJJLciSv
        tHwnDO1iuifqM+SpN557mAtF1Cl4zWzgo5tX5hZBBesmyk12ibmQ06lVPjgddkqU
        9rHsSaqjAtUMuEmqt3q/EkngHqqLxmAa1UGCQCG8HQKBgQDjWjj3iScFFxwQcAz6
        vwl+lpPbiDMs+4WrK+snVOW6xecffsaBV6/zmveApiH1MOkefDJJIMx11Tald3K7
        Xsx9PPiL12I4eIlKfVEfqA91DltHkL0zRkmaqBMtWu0peZv/RY8CnoPvnzwCU4LU
        LEGVVydVXxepiJ6xxiDfHcjxHwKBgQDd+/0A0y1mVPU0jCBQJxycHKE5pFGYhbad
        Lb2/rUiwjatn8IVixPlLn7n79D2v95UUjGQTsv5rZ9vTx1cAndM4UXiOoHka0OD3
        DHgkOpofz4o1h/vifFciOw2bcS+/aagfU2MZDSitn/pm4IMh45erL+DJ2WZCXPQ0
        aR8VhsWn5wKBgQCn4dWzJDoGDjyQ/sz2096k9XgVYgu4KbtY3MN2dcB2HPFAVpMq
        q5+oGUSuYP8uWYGrGzbevTN9x4XkxcGZDrWdvUojqVZEMO3gbY1b/PP9Ei7hN8Ye
        eMadR4NxuHTsbXp+E9U4r+jpJwJfDV/MYSnEp2jKJ8AHVnUo/Q8E8q+RLQKBgQCC
        aZY7s9UKN4NO+bvKGxA9zrwRRy4Asx2TvdmqED2SK8i1aaKTYjErco0rLlRHWuak
        ic4JnLDHnN6SzpuYayA6B/MRp8k+LdTcjuDON/dwFNeXl2otpurx20ulNJvekk4J
        CU5A23A4gLH1WpTvhewG0Dv5mdTvy/hUCiYO2XyppQKBgBA2CXeJ4VR/m6pwldgV
        rN5M2rxj89eKcxzSx/b3IEHBwtHI5Iw0Pz117A5AUkbZ2cNP1fr3VjZ+d3o9Q0eT
        pWmJxd9Z5ezxHva7pdu2l4rlnEL2+ay1ul28XIQmZykABe0PXsU4efolORuyLill
        qqpT2oH7lbhuFqwu1RqsMfVG
        -----END PRIVATE KEY-----
    """.trimIndent()
}
