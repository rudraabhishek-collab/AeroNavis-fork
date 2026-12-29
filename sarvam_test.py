import os


def load_env(path: str = ".env") -> None:
    if os.path.exists(path):
        with open(path, "r", encoding="utf-8") as fh:
            for line in fh:
                line = line.strip()
                if line and not line.startswith("#") and "=" in line:
                    k, v = line.split("=", 1)
                    os.environ.setdefault(k.strip(), v.strip())

if __name__ == "__main__":
    from sarvamai import SarvamAI
    load_env()
    client = SarvamAI(api_subscription_key=os.environ["SARVAM_API_KEY"])
    response = client.chat.completions(
        model="sarvam-105b-conversations",
        messages=[{"role": "user", "content": "Say hello from AeroNavis in one short sentence."}],
    )
    print(response.choices[0].message.content)
