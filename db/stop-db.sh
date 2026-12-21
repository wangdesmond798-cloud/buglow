#!/usr/bin/env bash
# 关闭 BugFlow 项目专用 MySQL
exec "/c/Program Files/MySQL/MySQL Server 8.0/bin/mysqladmin.exe" \
  -h 127.0.0.1 -P 3307 -u root shutdown
