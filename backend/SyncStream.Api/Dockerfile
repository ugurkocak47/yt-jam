# --- build aşaması ---
FROM mcr.microsoft.com/dotnet/sdk:10.0 AS build
WORKDIR /src
COPY SyncStream.Api/SyncStream.Api.csproj SyncStream.Api/
RUN dotnet restore SyncStream.Api/SyncStream.Api.csproj
COPY SyncStream.Api/ SyncStream.Api/
RUN dotnet publish SyncStream.Api/SyncStream.Api.csproj -c Release -o /app/publish

# --- çalışma aşaması ---
FROM mcr.microsoft.com/dotnet/aspnet:10.0 AS runtime
WORKDIR /app
COPY --from=build /app/publish .
ENV ASPNETCORE_URLS=http://+:8080
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=10s \
    CMD wget -qO- http://localhost:8080/health || exit 1
ENTRYPOINT ["dotnet", "SyncStream.Api.dll"]
