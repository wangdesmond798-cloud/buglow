@echo off
rem 启动 BugFlow 项目专用 MySQL（端口 3307，仅监听 127.0.0.1）
"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqld.exe" --defaults-file="F:\BUGFLOW\db\my.ini" --console
