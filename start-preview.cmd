@echo off
title Nexus AI Mobile Preview
cd /d "%~dp0preview"
echo Starting Nexus AI Mobile Preview on http://localhost:4173 ...
start "" http://localhost:4173
node serve.mjs
