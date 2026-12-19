use axum::{
    body::Body,
    extract::{DefaultBodyLimit, State},
    http::{header, HeaderValue, StatusCode},
    response::{IntoResponse, Response},
    routing::{get, post},
    Json, Router,
};
use serde::Deserialize;
use serde_json::json;
use std::{
    net::SocketAddr,
    path::PathBuf,
    time::Duration,
};
use tower_http::services::{ServeDir, ServeFile};

#[derive(Clone)]
struct AppState {
    client: reqwest::Client,
    ml_url: String,
}

#[derive(Deserialize, serde::Serialize)]
struct AnalyzeRequest {
    text: String,
}

fn json_error(status: StatusCode, message: String) -> Response {
    (
        status,
        [(header::CONTENT_TYPE, "application/json")],
        json!({ "detail": message }).to_string(),
    )
        .into_response()
}

async fn health(State(state): State<AppState>) -> Response {
    match state
        .client
        .get(format!("{}/health", state.ml_url))
        .send()
        .await
    {
        Ok(resp) => {
            let status = StatusCode::from_u16(resp.status().as_u16())
                .unwrap_or(StatusCode::BAD_GATEWAY);
            let body = resp.text().await.unwrap_or_else(|_| "{}".into());
            (
                status,
                [(header::CONTENT_TYPE, "application/json")],
                body,
            )
                .into_response()
        }
        Err(err) => json_error(
            StatusCode::BAD_GATEWAY,
            format!("ML servisine ulaşılamadı: {err}"),
        ),
    }
}

async fn analyze(
    State(state): State<AppState>,
    Json(req): Json<AnalyzeRequest>,
) -> Response {
    let result = state
        .client
        .post(format!("{}/analyze", state.ml_url))
        .json(&req)
        .send()
        .await;

    match result {
        Ok(resp) => {
            let status = StatusCode::from_u16(resp.status().as_u16())
                .unwrap_or(StatusCode::BAD_GATEWAY);
            let content_type = resp
                .headers()
                .get(header::CONTENT_TYPE)
                .cloned()
                .unwrap_or_else(|| HeaderValue::from_static("application/json"));
            let body = resp.text().await.unwrap_or_default();
            let mut response = Response::new(Body::from(body));
            *response.status_mut() = status;
            response
                .headers_mut()
                .insert(header::CONTENT_TYPE, content_type);
            response
        }
        Err(err) => json_error(
            StatusCode::BAD_GATEWAY,
            format!("ML servisine ulaşılamadı: {err}"),
        ),
    }
}

#[tokio::main]
async fn main() {
    let manifest_dir = PathBuf::from(env!("CARGO_MANIFEST_DIR"));
    let static_dir = std::env::var("STATIC_DIR")
        .map(PathBuf::from)
        .unwrap_or_else(|_| manifest_dir.join("static"));
    let samples_dir = std::env::var("SAMPLES_DIR")
        .map(PathBuf::from)
        .unwrap_or_else(|_| {
            manifest_dir
                .parent()
                .expect("server dir has a parent")
                .join("samples")
        });
    let index_file = static_dir.join("index.html");

    let static_service =
        ServeDir::new(&static_dir).not_found_service(ServeFile::new(&index_file));
    let samples_service = ServeDir::new(&samples_dir);

    let ml_url = std::env::var("ML_URL").unwrap_or_else(|_| "http://127.0.0.1:8000".into());
    let bind: SocketAddr = std::env::var("BIND")
        .unwrap_or_else(|_| "127.0.0.1:3000".into())
        .parse()
        .expect("BIND must be host:port");

    let client = reqwest::Client::builder()
        .timeout(Duration::from_secs(120))
        .build()
        .expect("build HTTP client");

    let state = AppState {
        client,
        ml_url: ml_url.trim_end_matches('/').to_string(),
    };

    let app = Router::new()
        .route("/api/analyze", post(analyze))
        .route("/health", get(health))
        .nest_service("/samples", samples_service)
        .fallback_service(static_service)
        .layer(DefaultBodyLimit::max(1_000_000))
        .with_state(state);

    println!("[server] static: {}", static_dir.display());
    println!("[server] samples: {}", samples_dir.display());
    println!("[server] ML: {ml_url}");
    println!("[server] listening on http://{bind}");

    let listener = tokio::net::TcpListener::bind(bind)
        .await
        .expect("bind address");
    axum::serve(listener, app).await.expect("serve");
}
