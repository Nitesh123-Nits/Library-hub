# PII Shield playground

A small loan application with PII Shield built in. Its page shows what you typed next to what really reached the log,
the API response and a pretend credit bureau.

## Run it

You need **Java 17 or newer** (`java -version`). Nothing else: no database, no Kafka.

**With the downloaded file:**

```bash
java -jar pii-shield-playground.jar
```

**From the source code** (also needs Maven), in the `pii-shield` folder:

```bash
mvn clean install
java -jar pii-shield-sample/target/pii-shield-playground.jar
```

Then open **http://localhost:8080**. Stop it with `Ctrl+C`.

If port 8080 is taken, add `--server.port=8090` and open that port instead.
The page opens only on the same computer, because it shows unmasked values on purpose.

## What to test

| Try this | You should see |
|---|---|
| Click **Apply** | Log and response masked. The credit bureau still gets the real PAN, mobile and account number |
| Click **Make it fail** | The error response and the stack trace are masked too |
| Click **Mask it** | OTP, token, email, UPI ID and account number are hidden. The loan ID and trace ID are left alone |
| Paste one of your own log formats, with made-up values | Anything that stays readable needs a new entry under `pii-shield.keys` |
| Type `customer Asha Rao called` | **Not masked.** A name with no field name beside it has no pattern to detect: a real limit |
| Type `loan id 9876543210` | Masked, though it is not a mobile number: the known false positive |

## See the difference without it

Stop the app and start it with PII Shield off. The same page now shows what leaks:

```bash
java -jar pii-shield-playground.jar --pii-shield.enabled=false
```

Other settings can be tried the same way:

```bash
# JSON logs in the console, still masked
java -jar pii-shield-playground.jar --logging.structured.format.console=ecs

# stop treating 10-digit numbers as mobile numbers
java -jar pii-shield-playground.jar --pii-shield.disabled-patterns=mobile

# mask a field name of your own
java -jar pii-shield-playground.jar --pii-shield.keys.account-number=loanRef
```

## How it is wired

| File | Shows |
|---|---|
| `pom.xml` | The one dependency that is needed |
| `LoanApplicationController` | A careless log line, `@Sensitive` response fields, and an error message with a PAN in it |
| `CreditBureauClient` | An outgoing call that keeps real values |
| `PlaygroundController` | Using `PiiMasker` directly |
| `application.yml` | Extra field names and a custom pattern |
| `RecentLogAppender` | An ordinary Logback appender that feeds the page. PII Shield covers it without any configuration |
