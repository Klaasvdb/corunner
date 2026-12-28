FROM python:3.13-slim
WORKDIR /app
COPY sport.py index.html pagina.js ./
ENV PYTHONUNBUFFERED=1
HEALTHCHECK --interval=60s --timeout=5s CMD python -I -c "import urllib.request as u; u.urlopen('http://127.0.0.1:8000/gezond', timeout=4)"
CMD ["python", "-I", "sport.py"]
