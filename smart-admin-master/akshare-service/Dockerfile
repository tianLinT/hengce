FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    TZ=Asia/Shanghai

WORKDIR /app

COPY requirements.txt ./
RUN pip install --no-cache-dir --timeout 120 --retries 10 --index-url https://mirrors.cloud.tencent.com/pypi/simple -r requirements.txt

COPY app ./app
COPY application.yaml ./application.yaml

EXPOSE 18081

CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "18081", "--workers", "1", "--timeout-keep-alive", "5", "--limit-concurrency", "30"]