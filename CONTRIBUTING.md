# Участие в проекте / Contributing

Проект открытый, вклад приветствуется: исправления, переводы, раскладки, словарные инструменты. / The project is open; fixes, translations, layouts and tools are welcome.

- Отправляя вклад, вы соглашаетесь, что он распространяется на условиях Apache License 2.0 (раздел 5), если вы явно не указали иное. / By submitting a contribution you agree that it is licensed under the Apache License 2.0 (section 5) unless you state otherwise explicitly.
- В исходном коде нет комментариев и упоминаний компаний и продуктов; названия API и сборки — исключение. Следуйте этому правилу. / The source has no comments and no mentions of companies or products (API and build names are the exception); please follow this rule.
- Перед отправкой запустите `gradle testDebugUnitTest`. Новое поведение покрывайте тестами для чистых классов (без Android). / Run `gradle testDebugUnitTest` before submitting and cover new pure (non-Android) logic with tests.
- Переводы: `app/src/main/resources/l10n.tsv`, по строке на язык (первая — русские ключи, порядок как в `L10n.LANGS`). Для правки разверните в таблицу: `python3 app/tools/l10n.py table`, затем обязательно соберите обратно: `python3 app/tools/l10n.py pack`. / UI strings live in `app/src/main/resources/l10n.tsv`, one line per language (the first holds the Russian keys, order as in `L10n.LANGS`). To edit, run `python3 app/tools/l10n.py table`, then always pack it back with `python3 app/tools/l10n.py pack`.
- Не добавляйте разрешение на доступ в интернет, аналитику и сбор данных. / Do not add the internet permission, analytics or data collection.
