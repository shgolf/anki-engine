# anki-engine

Obsidian vault をマスターデータとする自作間隔反復(SRS)システム。SM-2 アルゴリズムで復習スケジュールを管理する。

## セットアップ

### 前提

- Java 17 (Amazon Corretto 推奨)
- Docker Desktop

### 起動

```bash
# PostgreSQL を起動
docker compose up -d

# vault パスを設定（環境変数で上書き可）
export ANKI_VAULT_PATH=/path/to/your/obsidian-vault

# 初回同期
./gradlew bootRun --args="sync"
```

### テスト実行

Docker が起動している状態で:

```bash
./gradlew test
```

---

## コマンド一覧

```
./gradlew bootRun --args="sync"
./gradlew bootRun --args="today [--deck <デッキ名>]"
./gradlew bootRun --args="review <card-id> <grade>"
./gradlew bootRun --args="stats"
```

| コマンド | 動作 |
|---|---|
| `sync` | vault の `anki/` ディレクトリを走査して DB と同期する |
| `today` | 今日の復習対象を一覧表示（`--deck` で絞り込み可） |
| `review <id> <grade>` | grade を記録して SM-2 を適用、次回復習日を表示 |
| `stats` | デッキ別の統計（総数・今日の対象数・7日正答率） |

card-id は UUID の先頭 8 桁（short form）を受け付けます。

---

## grade 早見表

| grade | 意味 |
|---|---|
| 5 | 完璧に即答 |
| 4 | 正解、少し考えた |
| 3 | 正解、かなり苦労した |
| 2 | 不正解、答えを見れば思い出せた |
| 1 | 不正解、見覚えはある |
| 0 | 完全に忘れていた |

grade >= 3 が「正解」扱い。grade <= 2 は間隔をリセットして翌日に出し直し。

---

## カードフォーマット

vault の `anki/` 配下に 2 階層で配置する:

```
<vault-root>/anki/
  ├── stats/          # フォルダ名がデッキ名
  │   └── card.md
  └── russian/
      └── card.md
```

### ファイル構造

```markdown
---
id: 8f3a2c1e-9b4d-4e6f-a1b2-c3d4e5f6a7b8   # 省略すると自動付与
tags: [検定論, 頻出]
suspend: false   # true にすると復習対象外（DB には保持）
---

## Q

質問本文（Markdown / 数式 $$ ... $$ 可）

## A

回答本文
```

- `id` が無いファイルは初回 `sync` 時に UUID v4 を自動付与してファイルを書き換えます
- `suspend: true` のカードは `today` の一覧に表示されません
- vault から削除されたカードは `archived` 扱いになります（DB から物理削除しません）

---

## 設定（application.yaml）

```yaml
anki:
  vault-path: /home/spica0919/obsidian-vault   # ANKI_VAULT_PATH で上書き可
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/anki
    username: anki
    password: anki
```
